package com.planner.tool;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.planner.domain.Enums.PreferenceFit;
import com.planner.planner.EvidenceValidator;
import com.planner.planner.ResearchState;
import com.planner.planner.RunContext;
import com.planner.planner.RunContext.Kind;
import com.planner.planner.Submission;
import com.planner.service.external.naver.PlaceObservation;

/**
 * 최종 추천 제출 Tool (구조화 결과 채널). 서버가 증거를 검증하고 통과한 이유만 남긴다 (§7.4).
 * 취향 일치 단계(사진 판단 결과)는 서버가 정하고 그 순서로 최대 3곳을 받는다. 취향을 확인하지 못한 후보도
 * 다른 근거가 있으면 버리지 않고 뒤로 보낸다. 사진상 취향과 다른 후보만 제외한다.
 */
public class RecommendationTool {

	static final int MAX_ITEMS = 3;

	private final RunContext ctx;

	private final ResearchState state;

	private final boolean hasPreferences;

	/** @param hasPreferences 이 카테고리에 사용자가 말한 취향이 있는지 (없으면 일치 단계를 매기지 않음) */
	public RecommendationTool(RunContext ctx, ResearchState state, boolean hasPreferences) {
		this.ctx = ctx;
		this.state = state;
		this.hasPreferences = hasPreferences;
	}

	public RecommendationTool(RunContext ctx, ResearchState state) {
		this(ctx, state, false);
	}

	private record Checked(ResearchState.Accepted accepted, int order) {
	}

	@Tool(description = "최종 추천을 제출한다. 이유마다 Tool 결과의 ref를 observationRef로 단다. 취향을 확인하지 못한 후보도 "
			+ "다른 근거가 있으면 포함한다. 한 번만 호출한다")
	public Map<String, Object> submitRecommendations(
			@ToolParam(description = "추천 후보 (최대 3곳을 서버가 고른다)") List<Submission.Item> items) {
		ctx.progress(state.category(), "추천 근거 검증 중");
		List<Checked> passed = new ArrayList<>();
		List<String> rejected = new ArrayList<>();
		int order = 0;
		for (Submission.Item item : items == null ? List.<Submission.Item>of() : items) {
			PlaceObservation p = state.place(item.placeId());
			if (p == null) {
				rejected.add(item.placeId() + ": findPlaces 결과에 없는 장소");
				continue;
			}
			if (state.excluded(p.name())) {
				rejected.add(p.name() + ": 제외 목록");
				continue;
			}
			if (passed.stream().anyMatch(c -> c.accepted().place().placeId().equals(p.placeId()))) {
				continue;
			}
			EvidenceValidator.Result v = EvidenceValidator.validate(item.placeId(), item.reasons(), ctx);
			v.rejected().forEach(r -> rejected.add(p.name() + ": " + r));
			if (v.accepted().isEmpty()) {
				rejected.add(p.name() + ": 검증된 이유가 없어 제외");
				continue;
			}
			List<String> verdicts = ctx.observations(p.placeId(), Kind.ASSESS).stream().map(o -> o.verdict()).toList();
			if (hasPreferences && verdicts.contains("MISMATCH") && !verdicts.contains("MATCH")) {
				rejected.add(p.name() + ": 사진상 취향과 다름");
				continue;
			}
			PreferenceFit fit = hasPreferences ? fit(verdicts) : null;
			passed.add(new Checked(new ResearchState.Accepted(p, v.accepted(),
					item.notes() == null ? List.of() : item.notes(), fit), order++));
		}
		// 취향 확인 → 일부 확인 → 미확인 → 사진 미확인 순, 같은 단계는 LLM이 낸 순서
		passed.sort(Comparator.comparingInt((Checked c) -> PreferenceFit.rank(c.accepted().fit()))
			.thenComparingInt(Checked::order));
		List<String> accepted = new ArrayList<>();
		for (Checked c : passed) {
			if (accepted.size() == MAX_ITEMS) {
				rejected.add(c.accepted().place().name() + ": 최대 " + MAX_ITEMS + "곳 (취향 일치 단계가 더 높은 후보 우선)");
				continue;
			}
			state.accept(c.accepted());
			accepted.add(c.accepted().place().name()
					+ (c.accepted().fit() == null ? "" : " (" + c.accepted().fit() + ")"));
		}
		state.markSubmitted();
		return Map.of("accepted", accepted, "rejected", rejected);
	}

	/** 사진 판단 결과 → 일치 단계. MISMATCH가 섞여도 MATCH가 있으면 일부 확인으로 본다 */
	static PreferenceFit fit(List<String> verdicts) {
		if (verdicts.isEmpty()) {
			return PreferenceFit.NOT_CHECKED;
		}
		long match = verdicts.stream().filter("MATCH"::equals).count();
		if (match == verdicts.size()) {
			return PreferenceFit.MATCH;
		}
		return match > 0 ? PreferenceFit.PARTIAL : PreferenceFit.UNKNOWN;
	}

}
