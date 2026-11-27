package com.planner.tool;

import java.util.List;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

/**
 * 요청 해석 결과 채널 (D4). LLM은 이 Tool 인자로 연산 목록을 넘기고, 서버(planner)가 규칙에 따라 적용한다.
 * 실행 자체는 아무것도 하지 않는다. 인자는 planner가 tool call에서 직접 읽는다.
 */
public class IntentTool {

	public record Op(@ToolParam(description = "SET | ADD | REMOVE | SELECT_CANDIDATE | UNSELECT | CONFIRM_CANDIDATE | UPDATE_TIME | MARK_FAILED | REPLACE_CONFIRMED | CHECK_BOOKING | ASK") String op,
			@ToolParam(description = "SET/ADD/REMOVE 대상 필드", required = false) String field,
			@ToolParam(description = "FLOWER | CAKE | RESTAURANT", required = false) String category,
			@ToolParam(description = "값", required = false) String value,
			@ToolParam(description = "후보 번호", required = false) Integer candidateNo,
			@ToolParam(description = "HH:mm", required = false) String time,
			@ToolParam(description = "사용자가 그 시간으로 예약·주문했다고 말했는지", required = false) Boolean userArranged,
			@ToolParam(description = "교체 의사가 드러난 사용자 원문 구절", required = false) String quote) {
	}

	public record Args(List<Op> ops, String reply) {
	}

	public static final String NAME = "recordUserIntent";

	@Tool(name = NAME, description = "사용자 메시지에서 해석한 연산 목록을 기록한다. 반드시 한 번 호출한다")
	public String recordUserIntent(@ToolParam(description = "연산 목록") List<Op> ops,
			@ToolParam(description = "ASK이거나 되물을 때 사용자에게 보낼 짧은 답", required = false) String reply) {
		return "recorded";
	}

}
