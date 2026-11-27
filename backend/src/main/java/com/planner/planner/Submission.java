package com.planner.planner;

import java.util.List;

import org.springframework.ai.tool.annotation.ToolParam;

/** submitRecommendations 인자. 증거 URL은 받지 않고 observationRef만 받는다 (§7.4). */
public final class Submission {

	private Submission() {
	}

	public record Item(@ToolParam(description = "findPlaces 결과의 placeId") String placeId,
			@ToolParam(description = "추천 이유 1~3개") List<Reason> reasons,
			@ToolParam(description = "확인하지 못한 점 (예: 영업시간 미확인)", required = false) List<String> notes) {
	}

	public record Reason(@ToolParam(description = "사용자에게 보여줄 이유 한 문장") String claim,
			@ToolParam(description = "CONFIRMED(출처에 명시) | INFERRED(사진·리뷰 판단) | ESTIMATED(경로 추정)") String basis,
			@ToolParam(description = "근거 관측 참조. Tool 결과의 ref 값을 그대로 쓴다") String observationRef) {
	}

}
