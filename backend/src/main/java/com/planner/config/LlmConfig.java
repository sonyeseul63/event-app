package com.planner.config;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.responses.OpenAiResponsesChatModel;
import org.springframework.ai.openai.responses.OpenAiResponsesChatOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.planner.planner.ModelUnavailableException;

/**
 * LLM Client 설정 (F1202). 벤더 구현체(OpenAiResponsesChatModel)는 여기서만 만들고, planner·tool·service는
 * Spring AI 추상화인 {@link ChatModel}에만 의존한다. 런타임 옵션은 공통 ToolCallingChatOptions로 넘기며
 * 모델이 기본 옵션(baseUrl·apiKey·model)에 합친다.
 *
 * gpt-6.1-sol은 Chat Completions에서 Tool을 쓸 수 없어 Responses API 모델을 쓴다 (P0 검증, §13).
 */
@Configuration
public class LlmConfig {

	@Bean
	ChatModel chatModel(PlannerProperties properties, ObservationRegistry registry) {
		PlannerProperties.Llm llm = properties.llm();
		if (!llm.configured()) {
			return new UnconfiguredChatModel();
		}
		OpenAiResponsesChatOptions defaults = OpenAiResponsesChatOptions.builder()
			.baseUrl(llm.baseUrl())
			.apiKey(llm.apiKey())
			.model(llm.model())
			.reasoningEffort(llm.reasoningEffort())
			.build();
		// observationRegistry를 넣어야 Langfuse trace가 남는다 (기본값 NOOP)
		return OpenAiResponsesChatModel.builder().options(defaults).observationRegistry(registry).build();
	}

	/** 키가 없을 때도 앱은 뜨고, LLM 호출 시점에 CONFIG_REQUIRED로 응답한다. */
	static class UnconfiguredChatModel implements ChatModel {

		@Override
		public ChatResponse call(Prompt prompt) {
			throw new ModelUnavailableException();
		}

	}

}
