package com.planner.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.jayway.jsonpath.JsonPath;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.observation.ChatModelObservationContext;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.tool.observation.ToolCallingObservationContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import tools.jackson.databind.json.JsonMapper;

import com.planner.ScriptedChatModel;
import com.planner.service.external.FixtureSerpApiClient;
import com.planner.service.external.SerpApiClient;

/**
 * 프롬프트·응답 본문과 Tool 인자·결과가 Langfuse가 읽는 span 속성으로 붙는지 확인한다.
 * Langfuse 실전송은 {@code LiveSmokeIT}에서 하고, 여기서는 (1) 속성 이름·형식과
 * (2) ObservationFilter bean이 실제 레지스트리에 등록되는지를 외부 호출 없이 검증한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LangfuseContentObservationFilterTest {

	/** 필터가 거쳐 간 관측 컨텍스트를 모아 두고 span 속성을 들여다본다. */
	static class CapturingHandler implements ObservationHandler<Observation.Context> {

		final List<Observation.Context> stopped = new CopyOnWriteArrayList<>();

		@Override
		public void onStop(Observation.Context context) {
			stopped.add(context);
		}

		@Override
		public boolean supportsContext(Observation.Context context) {
			return true;
		}

	}

	@TestConfiguration
	static class Fakes {

		@Bean
		@Primary
		ScriptedChatModel scriptedChatModel() {
			return new ScriptedChatModel();
		}

		@Bean
		@Primary
		SerpApiClient fixtureSerpApiClient() {
			return new FixtureSerpApiClient();
		}

		/** 운영에서는 dev 프로필 조건으로 등록된다 (LlmConfig). 여기서는 프로필과 무관하게 올린다. */
		@Bean
		LangfuseContentObservationFilter langfuseContentObservationFilter(JsonMapper mapper) {
			return new LangfuseContentObservationFilter(mapper);
		}

		@Bean
		CapturingHandler capturingHandler() {
			return new CapturingHandler();
		}

	}

	@Autowired
	MockMvc mvc;

	@Autowired
	CapturingHandler captured;

	@Autowired
	JsonMapper mapper;

	/** Tool 실행 관측에 Langfuse가 input/output으로 읽는 이름이 붙는다 (필터 bean이 레지스트리에 등록됐다는 증거). */
	@Test
	void toolCallArgumentsAndResultLandOnSpan() throws Exception {
		String sid = JsonPath.read(mvc.perform(post("/api/sessions")).andReturn().getResponse().getContentAsString(),
				"$.sessionId");
		mvc.perform(post("/api/sessions/{id}/messages", sid).contentType(MediaType.APPLICATION_JSON)
			.content("{\"text\":\"12월 5일 저녁 6시 강남역, 레터링 케이크 찾아줘\"}"));
		for (int i = 0; i < 120; i++) {
			String snapshot = mvc.perform(get("/api/sessions/{id}", sid)).andReturn().getResponse().getContentAsString();
			if (!"RUNNING".equals(JsonPath.read(snapshot, "$.activeRun.status"))) {
				break;
			}
			Thread.sleep(100);
		}

		List<Observation.Context> tools = captured.stopped.stream()
			.filter(ToolCallingObservationContext.class::isInstance)
			.toList();
		assertThat(tools).as("Tool 실행 관측이 잡혀야 한다").isNotEmpty();
		assertThat(tools).allSatisfy(c -> {
			assertThat(keys(c)).contains(LangfuseContentObservationFilter.TOOL_ARGUMENTS);
			assertThat(keys(c)).contains(LangfuseContentObservationFilter.TOOL_RESULT);
		});
		assertThat(value(tools.get(0), LangfuseContentObservationFilter.TOOL_ARGUMENTS)).startsWith("{");
	}

	/** 프롬프트는 Langfuse가 대화로 렌더링하는 [{role, content}] JSON으로 들어간다. */
	@Test
	void promptAndCompletionAreSerializedAsChatMessages() throws Exception {
		LangfuseContentObservationFilter filter = new LangfuseContentObservationFilter(mapper);
		ChatModelObservationContext ctx = ChatModelObservationContext.builder()
			.prompt(new Prompt(List.of(new SystemMessage("너는 조사 담당이다"), new UserMessage("조사를 시작해."))))
			.provider("openai")
			.build();
		ctx.setResponse(new ChatResponse(List.of(new Generation(AssistantMessage.builder()
			.content("강남고망고케이크를 추천해요")
			.toolCalls(List.of(new AssistantMessage.ToolCall("c1", "function", "findPlaces", "{\"query\":\"강남역 케이크\"}")))
			.build()))));

		filter.map(ctx);

		String prompt = value(ctx, LangfuseContentObservationFilter.PROMPT);
		assertThat(mapper.readTree(prompt)).hasSize(2);
		assertThat(mapper.readTree(prompt).get(0).get("role").asText()).isEqualTo("system");
		assertThat(mapper.readTree(prompt).get(1).get("content").asText()).isEqualTo("조사를 시작해.");

		String completion = value(ctx, LangfuseContentObservationFilter.COMPLETION);
		assertThat(mapper.readTree(completion).get(0).get("content").asText()).isEqualTo("강남고망고케이크를 추천해요");
		assertThat(mapper.readTree(completion).get(0).get("tool_calls").get(0).get("name").asText())
			.isEqualTo("findPlaces");
	}

	/** 긴 본문은 OTLP 요청이 비대해지지 않도록 자른다. */
	@Test
	void longContentIsTruncated() {
		String cut = LangfuseContentObservationFilter.cut("가".repeat(LangfuseContentObservationFilter.MAX_CHARS + 500));
		assertThat(cut).hasSize(LangfuseContentObservationFilter.MAX_CHARS + "…(생략)".length()).endsWith("…(생략)");
	}

	private static List<String> keys(Observation.Context c) {
		return c.getHighCardinalityKeyValues().stream().map(kv -> kv.getKey()).toList();
	}

	private static String value(Observation.Context c, String key) {
		return c.getHighCardinalityKeyValues()
			.stream()
			.filter(kv -> key.equals(kv.getKey()))
			.findFirst()
			.orElseThrow(() -> new AssertionError(key + " 속성이 없다"))
			.getValue();
	}

}
