package com.planner.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.observation.ChatModelObservationContext;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.tool.observation.ToolCallingObservationContext;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Langfuse에 LLM 프롬프트·응답 본문과 Tool 인자·결과를 남긴다. 개발 프로필 전용 (§개인정보: 출발지·약속 장소가 프롬프트에 포함된다).
 *
 * Spring AI 2.1 기본 구현으로는 Langfuse에 본문이 보이지 않는다.
 * <ul>
 * <li>{@code ChatModelPromptContentObservationHandler}·{@code ChatModelCompletionObservationHandler}는 본문을
 * logger로만 내보내고 span 속성에 넣지 않는다 (ChatModel 관측에 PROMPT/COMPLETION 키 자체가 없다).</li>
 * <li>{@code ToolCallingContentObservationFilter}는 span에 넣지만 이름이 {@code spring.ai.tool.call.*}이라
 * Langfuse가 input/output으로 인식하지 못하고 metadata로만 받는다.</li>
 * </ul>
 * 그래서 Langfuse가 input/output으로 읽는 이름으로 직접 붙인다.
 */
public class LangfuseContentObservationFilter implements ObservationFilter {

	/** Langfuse가 observation input으로 읽는 속성 */
	static final String PROMPT = "gen_ai.prompt";

	/** Langfuse가 observation output으로 읽는 속성 */
	static final String COMPLETION = "gen_ai.completion";

	static final String TOOL_ARGUMENTS = "gen_ai.tool.call.arguments";

	static final String TOOL_RESULT = "gen_ai.tool.call.result";

	/** span 속성 하나의 상한. 리뷰·사진 판단 결과가 길어 OTLP 요청이 비대해지는 것을 막는다. */
	static final int MAX_CHARS = 16_000;

	private static final Logger log = LoggerFactory.getLogger(LangfuseContentObservationFilter.class);

	private final JsonMapper mapper;

	public LangfuseContentObservationFilter(JsonMapper mapper) {
		this.mapper = mapper;
	}

	@Override
	public Observation.Context map(Observation.Context context) {
		if (context instanceof ChatModelObservationContext chat) {
			add(context, PROMPT, prompt(chat.getRequest()));
			add(context, COMPLETION, completion(chat.getResponse()));
		}
		else if (context instanceof ToolCallingObservationContext tool) {
			add(context, TOOL_ARGUMENTS, tool.getToolCallArguments());
			add(context, TOOL_RESULT, tool.getToolCallResult());
		}
		return context;
	}

	/** 관측은 부가 기능이다. 직렬화에 실패하거나 값이 없으면 그 속성만 건너뛴다. */
	private void add(Observation.Context context, String key, String value) {
		if (value == null || value.isEmpty()) {
			return;
		}
		context.addHighCardinalityKeyValue(KeyValue.of(key, cut(value)));
	}

	/** Langfuse가 대화 형태로 렌더링하도록 [{role, content}, ...] JSON으로 넘긴다. */
	private String prompt(Prompt request) {
		if (request == null) {
			return null;
		}
		List<Map<String, Object>> messages = new ArrayList<>();
		for (Message m : request.getInstructions()) {
			messages.add(message(m.getMessageType().getValue(), m.getText(), null));
		}
		return json(messages);
	}

	private String completion(ChatResponse response) {
		if (response == null) {
			return null;
		}
		List<Map<String, Object>> messages = new ArrayList<>();
		for (Generation g : response.getResults()) {
			AssistantMessage out = g.getOutput();
			if (out == null) {
				continue;
			}
			List<Map<String, Object>> calls = new ArrayList<>();
			for (AssistantMessage.ToolCall c : out.getToolCalls()) {
				calls.add(Map.of("name", nz(c.name()), "arguments", nz(c.arguments())));
			}
			messages.add(message("assistant", out.getText(), calls.isEmpty() ? null : calls));
		}
		return json(messages);
	}

	private Map<String, Object> message(String role, String content, List<Map<String, Object>> toolCalls) {
		Map<String, Object> m = new java.util.LinkedHashMap<>();
		m.put("role", role);
		m.put("content", nz(content));
		if (toolCalls != null) {
			m.put("tool_calls", toolCalls);
		}
		return m;
	}

	private String json(List<Map<String, Object>> messages) {
		if (messages.isEmpty()) {
			return null;
		}
		try {
			return mapper.writeValueAsString(messages);
		}
		catch (JacksonException e) {
			log.debug("관측 본문 직렬화 실패: {}", e.getMessage());
			return null;
		}
	}

	static String cut(String s) {
		return s.length() <= MAX_CHARS ? s : s.substring(0, MAX_CHARS) + "…(생략)";
	}

	static String nz(String s) {
		return s == null ? "" : s;
	}

}
