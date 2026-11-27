package com.planner.planner;

import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;

import com.planner.config.PromptConfig;

/**
 * ⑦ 응답 작성 (F1205). 검증을 통과한 실행 결과(Resource)만 프롬프트에 넣어 LLM이 최종 답을 쓰게 한다.
 * LLM 호출이 실패하면 같은 결과로 만든 템플릿 문장을 쓴다.
 */
@Component
public class ReplyWriter {

	private final ChatModel chatModel;

	private final PromptConfig prompts;

	public ReplyWriter(ChatModel chatModel, PromptConfig prompts) {
		this.chatModel = chatModel;
		this.prompts = prompts;
	}

	public String write(String resultSummary, String fallback) {
		try {
			String system = prompts.render("reply", Map.of("result", resultSummary));
			String text = chatModel.call(new Prompt(List.of(new SystemMessage(system), new UserMessage("응답을 작성해."))))
				.getResult()
				.getOutput()
				.getText();
			return text == null || text.isBlank() ? fallback : text.strip();
		}
		catch (RuntimeException e) {
			return fallback;
		}
	}

}
