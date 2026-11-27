package com.planner.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.planner.ScriptedChatModel;
import com.planner.service.external.FixtureSerpApiClient;
import com.planner.service.external.SerpApiClient;

/**
 * 재계획 (F1206): 첫 조사에서 근거 없는 추천만 나와 0곳이 되면, 서버가 범위를 넓혀 카테고리당 1번 다시 조사한다.
 * LLM은 가짜(첫 조사는 존재하지 않는 ref, 재조사는 실제 ref 제출), SerpApi는 fixture.
 */
@SpringBootTest
@AutoConfigureMockMvc
class RetryResearchFlowTest {

	/** 시스템 프롬프트에 "재조사" 지시가 있는지로 첫 조사와 재조사를 구분한다 */
	static class RetryScriptedModel implements ChatModel {

		final List<String> calls = new CopyOnWriteArrayList<>();

		@Override
		public ChatResponse call(Prompt prompt) {
			List<String> tools = prompt.getOptions() instanceof ToolCallingChatOptions o && o.getToolCallbacks() != null
					? o.getToolCallbacks().stream().map(ToolCallback::getToolDefinition).map(d -> d.name()).toList()
					: List.of();
			List<Message> history = prompt.getInstructions();
			if (tools.contains("recordUserIntent")) {
				calls.add("intent");
				return tool("recordUserIntent", """
						{"ops":[{"op":"SET","field":"meetingPlace","value":"강남역"},
						        {"op":"ADD","field":"category","category":"CAKE"},
						        {"op":"ADD","field":"preference","category":"CAKE","value":"레터링 케이크"}]}""");
			}
			if (tools.contains("findPlaces")) {
				boolean retry = history.stream()
					.anyMatch(m -> m instanceof SystemMessage sm && sm.getText().contains("재조사"));
				if (!(history.get(history.size() - 1) instanceof ToolResponseMessage)) {
					calls.add(retry ? "findPlaces:retry" : "findPlaces");
					return tool("findPlaces", retry ? "{\"query\":\"강남구 케이크\"}" : "{\"query\":\"강남역 레터링 케이크\"}");
				}
				calls.add(retry ? "submit:retry" : "submit");
				String ref = retry ? "place:" + ScriptedChatModel.CAKE_PLACE : "place:does-not-exist";
				return tool("submitRecommendations", """
						{"items":[{"placeId":"%s","reasons":[
						  {"claim":"강남구에 있는 케이크 전문점이에요","basis":"CONFIRMED","observationRef":"%s"}],
						  "notes":[]}]}""".formatted(ScriptedChatModel.CAKE_PLACE, ref));
			}
			calls.add("reply");
			return new ChatResponse(List.of(new Generation(new AssistantMessage("범위를 넓혀 1곳을 찾았어요."))));
		}

		private static ChatResponse tool(String name, String args) {
			AssistantMessage m = AssistantMessage.builder()
				.toolCalls(List.of(new AssistantMessage.ToolCall("call-" + name, "function", name, args)))
				.build();
			return new ChatResponse(List.of(new Generation(m)));
		}

	}

	@TestConfiguration
	static class Fakes {

		@Bean
		@Primary
		RetryScriptedModel retryScriptedModel() {
			return new RetryScriptedModel();
		}

		@Bean
		@Primary
		SerpApiClient fixtureSerpApiClient() {
			return new FixtureSerpApiClient();
		}

	}

	@Autowired
	MockMvc mvc;

	@Autowired
	RetryScriptedModel model;

	@Test
	void zeroVerifiedCandidatesTriggersOneWiderRetry() throws Exception {
		String sid = JsonPath.read(mvc.perform(post("/api/sessions")).andReturn().getResponse().getContentAsString(),
				"$.sessionId");
		mvc.perform(post("/api/sessions/{id}/messages", sid).contentType(MediaType.APPLICATION_JSON)
			.content("{\"text\":\"강남역 근처 레터링 케이크 찾아줘\"}"));

		String snapshot = null;
		for (int i = 0; i < 100; i++) {
			snapshot = mvc.perform(get("/api/sessions/{id}", sid))
				.andReturn()
				.getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
			if (!"RUNNING".equals(JsonPath.read(snapshot, "$.activeRun.status"))) {
				break;
			}
			Thread.sleep(100);
		}

		assertThat((String) JsonPath.read(snapshot, "$.activeRun.status")).isEqualTo("SUCCEEDED");
		// 첫 조사 → 0곳 → 재조사 1회 → 응답 (재조사는 한 번뿐)
		assertThat(model.calls).containsSubsequence("findPlaces", "submit", "findPlaces:retry", "submit:retry", "reply");
		assertThat(model.calls.stream().filter(c -> c.startsWith("findPlaces")).count()).isEqualTo(2);
		List<String> notes = JsonPath.read(snapshot, "$.candidates[0].notes");
		assertThat(notes.get(0)).contains("범위를 넓혀 찾은 후보");
		List<String> claims = JsonPath.read(snapshot, "$.candidates[0].reasons[*].claim");
		assertThat(claims).containsExactly("강남구에 있는 케이크 전문점이에요");
	}

}
