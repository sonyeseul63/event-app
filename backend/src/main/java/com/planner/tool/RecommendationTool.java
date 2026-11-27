package com.planner.tool;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.planner.planner.EvidenceValidator;
import com.planner.planner.ResearchState;
import com.planner.planner.RunContext;
import com.planner.planner.Submission;
import com.planner.service.external.naver.PlaceObservation;

/**
 * 최종 추천 제출 Tool (구조화 결과 채널). 서버가 증거를 검증하고 통과한 이유만 남긴다 (§7.4).
 */
public class RecommendationTool {

	static final int MAX_ITEMS = 3;

	private final RunContext ctx;

	private final ResearchState state;

	public RecommendationTool(RunContext ctx, ResearchState state) {
		this.ctx = ctx;
		this.state = state;
	}

	@Tool(description = "최종 추천을 제출한다. 이유마다 Tool 결과의 ref를 observationRef로 단다. 한 번만 호출한다")
	public Map<String, Object> submitRecommendations(
			@ToolParam(description = "추천 후보 최대 3곳") List<Submission.Item> items) {
		ctx.progress(state.category(), "추천 근거 검증 중");
		List<String> accepted = new ArrayList<>();
		List<String> rejected = new ArrayList<>();
		for (Submission.Item item : items == null ? List.<Submission.Item>of() : items) {
			if (state.accepted().size() == MAX_ITEMS) {
				rejected.add(item.placeId() + ": 최대 " + MAX_ITEMS + "곳");
				continue;
			}
			PlaceObservation p = state.place(item.placeId());
			if (p == null) {
				rejected.add(item.placeId() + ": findPlaces 결과에 없는 장소");
				continue;
			}
			if (state.excluded(p.name())) {
				rejected.add(p.name() + ": 제외 목록");
				continue;
			}
			EvidenceValidator.Result v = EvidenceValidator.validate(item.placeId(), item.reasons(), ctx);
			v.rejected().forEach(r -> rejected.add(p.name() + ": " + r));
			if (v.accepted().isEmpty()) {
				rejected.add(p.name() + ": 검증된 이유가 없어 제외");
				continue;
			}
			state.accept(new ResearchState.Accepted(p, v.accepted(), item.notes() == null ? List.of() : item.notes()));
			accepted.add(p.name());
		}
		state.markSubmitted();
		return Map.of("accepted", accepted, "rejected", rejected);
	}

}
