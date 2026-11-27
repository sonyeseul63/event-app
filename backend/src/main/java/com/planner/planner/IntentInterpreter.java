package com.planner.planner;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.stereotype.Component;

import com.planner.config.ClockConfig;
import com.planner.config.PromptConfig;
import com.planner.domain.Candidate;
import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.CandidateStatus;
import com.planner.service.MemberService;
import com.planner.tool.IntentTool;
import com.planner.tool.MemberTool;

import tools.jackson.databind.json.JsonMapper;

/**
 * ① 요청 해석. LLM은 recordUserIntent로 연산 목록만 넘기고 적용은 서버가 한다.
 * "집에서 출발"처럼 회원 정보가 필요하면 getMemberProfile → recordUserIntent로 연쇄 호출한다 (F1204).
 */
@Component
public class IntentInterpreter {

	static final int MAX_ROUNDS = 3;

	private final ChatModel chatModel;

	private final ToolCallingManager toolCallingManager;

	private final PromptConfig prompts;

	private final MemberService members;

	private final JsonMapper json;

	private final Clock clock;

	public IntentInterpreter(ChatModel chatModel, ToolCallingManager toolCallingManager, PromptConfig prompts,
			MemberService members, JsonMapper json, Clock clock) {
		this.chatModel = chatModel;
		this.toolCallingManager = toolCallingManager;
		this.prompts = prompts;
		this.members = members;
		this.json = json;
		this.clock = clock;
	}

	public IntentTool.Args interpret(String userMessage, ConstraintState constraints, List<Candidate> candidates,
			Long memberId, List<Message> recentTurns) {
		String system = prompts.render("intent",
				Map.of("today", LocalDate.now(clock.withZone(ClockConfig.SEOUL)).toString(), "constraints",
						json.writeValueAsString(constraints), "candidates", describe(candidates)));
		var options = ToolCallingChatOptions.builder()
			.toolCallbacks(ToolCallbacks.from(new IntentTool(), new MemberTool(members, memberId)))
			.build();
		List<Message> history = new ArrayList<>();
		history.add(new SystemMessage(system));
		history.addAll(recentTurns);
		history.add(new UserMessage(userMessage));
		Prompt prompt = new Prompt(history, options);
		for (int round = 1; round <= MAX_ROUNDS; round++) {
			ChatResponse res = chatModel.call(prompt);
			AssistantMessage out = res.getResult().getOutput();
			for (AssistantMessage.ToolCall call : out.getToolCalls()) {
				if (IntentTool.NAME.equals(call.name())) {
					return parse(call.arguments());
				}
			}
			if (out.getToolCalls().isEmpty()) {
				return new IntentTool.Args(List.of(ask()), out.getText());
			}
			prompt = new Prompt(toolCallingManager.executeToolCalls(prompt, res).conversationHistory(), options);
		}
		return new IntentTool.Args(List.of(ask()), "요청을 정확히 이해하지 못했어요. 조금 더 구체적으로 말씀해 주세요.");
	}

	IntentTool.Args parse(String arguments) {
		try {
			IntentTool.Args args = json.readValue(arguments, IntentTool.Args.class);
			return new IntentTool.Args(args.ops() == null ? List.of() : args.ops(), args.reply());
		}
		catch (RuntimeException e) {
			return new IntentTool.Args(List.of(ask()), "요청을 정확히 이해하지 못했어요. 다시 말씀해 주세요.");
		}
	}

	static IntentTool.Op ask() {
		return new IntentTool.Op("ASK", null, null, null, null, null, null, null);
	}

	static String describe(List<Candidate> candidates) {
		String rows = candidates.stream()
			.filter(c -> c.status() != CandidateStatus.REJECTED)
			.map(c -> c.displayNo() + " | " + c.category() + " | " + c.place().name() + " | " + c.status()
					+ (c.scheduledTime() == null ? "" : " " + c.scheduledTime().value()))
			.collect(Collectors.joining("\n"));
		return rows.isEmpty() ? "(없음)" : rows;
	}

}
