package com.planner;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;

/**
 * 테스트용 LLM. 프롬프트에 걸린 Tool 이름과 대화 상태를 보고 정해진 Tool 호출을 돌려준다.
 * 실제 LLM 없이 planner의 루프·연쇄 호출·검증·저장을 검증한다.
 */
public class ScriptedChatModel implements ChatModel {

	/** 강남고망고케이크 (fixture naver_maps_cake.json 첫 번째) */
	public static final String CAKE_PLACE = "1144566797";

	public final List<String> calls = new CopyOnWriteArrayList<>();

	@Override
	public ChatResponse call(Prompt prompt) {
		List<String> tools = prompt.getOptions() instanceof ToolCallingChatOptions o && o.getToolCallbacks() != null
				? o.getToolCallbacks().stream().map(ToolCallback::getToolDefinition).map(d -> d.name()).toList()
				: List.of();
		List<Message> history = prompt.getInstructions();
		Message last = history.get(history.size() - 1);
		if (tools.contains("recordUserIntent")) {
			calls.add("intent");
			String user = lastUser(history);
			if (user.contains("1번")) {
				return tool("recordUserIntent", "{\"ops\":[{\"op\":\"SELECT_CANDIDATE\",\"candidateNo\":1}]}");
			}
			return tool("recordUserIntent", """
					{"ops":[{"op":"SET","field":"meetingPlace","value":"강남역"},
					        {"op":"SET","field":"appointmentAt","value":"2026-12-05T18:00"},
					        {"op":"ADD","field":"category","category":"CAKE"},
					        {"op":"ADD","field":"preference","category":"CAKE","value":"레터링 케이크"}]}""");
		}
		if (tools.contains("findPlaces")) {
			if (!(last instanceof ToolResponseMessage)) {
				calls.add("findPlaces");
				return tool("findPlaces", "{\"query\":\"강남역 레터링 케이크\"}");
			}
			calls.add("submitRecommendations");
			return tool("submitRecommendations", """
					{"items":[{"placeId":"%s","reasons":[
					  {"claim":"강남역 근처 케이크 전문점이에요","basis":"CONFIRMED","observationRef":"place:%s"},
					  {"claim":"저녁 늦게까지 영업해요","basis":"CONFIRMED","observationRef":"hours:%s"},
					  {"claim":"사진상 레터링이 예뻐요","basis":"INFERRED","observationRef":"assess:%s:0"}],
					  "notes":["가격 미확인"]}]}""".formatted(CAKE_PLACE, CAKE_PLACE, CAKE_PLACE, CAKE_PLACE));
		}
		calls.add("reply");
		return new ChatResponse(List.of(new Generation(new AssistantMessage("1번 강남고망고케이크를 추천해요. 마음에 드는 후보를 골라 주세요."))));
	}

	private static String lastUser(List<Message> history) {
		for (int i = history.size() - 1; i >= 0; i--) {
			if (history.get(i) instanceof UserMessage u) {
				return u.getText();
			}
		}
		return "";
	}

	private static ChatResponse tool(String name, String args) {
		AssistantMessage m = AssistantMessage.builder()
			.toolCalls(List.of(new AssistantMessage.ToolCall("call-" + name, "function", name, args)))
			.build();
		return new ChatResponse(List.of(new Generation(m)));
	}

}
