package com.planner.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.Category;
import com.planner.domain.Enums.PreferenceFit;
import com.planner.planner.ResearchState;
import com.planner.planner.RunContext;
import com.planner.planner.RunContext.Kind;
import com.planner.planner.RunContext.Observation;
import com.planner.planner.Submission;
import com.planner.service.external.naver.NaverMapsParser;
import com.planner.service.external.naver.PlaceObservation;

import tools.jackson.databind.json.JsonMapper;

/**
 * 취향 일치 단계: 사진으로 취향을 확인하지 못한 후보도 다른 근거가 있으면 버리지 않고 뒤로 보낸다.
 * 확인됨 → 일부 확인 → 미확인 → 사진 미확인 순으로 최대 3곳, 사진상 취향과 다른 후보는 제외.
 */
class RecommendationFitTest {

	@Test
	@SuppressWarnings("unchecked")
	void unknownFitIsKeptButRankedBelowMatches() throws Exception {
		List<PlaceObservation> places;
		try (InputStream in = getClass().getResourceAsStream("/fixtures/serpapi/naver_maps_cake.json")) {
			places = NaverMapsParser.parse(JsonMapper.builder().build().readTree(in));
		}
		RunContext ctx = new RunContext("r1", "s1", ConstraintState.empty(), Clock.systemUTC(), Duration.ofSeconds(60),
				(c, l) -> {
				});
		ResearchState state = new ResearchState(Category.CAKE, Set.of());
		PlaceObservation unknown = places.get(0), match = places.get(1), mismatch = places.get(2),
				notChecked = places.get(3), partial = places.get(4);
		for (PlaceObservation p : List.of(unknown, match, mismatch, notChecked, partial)) {
			state.addPlace(p);
			ctx.record(new Observation("place:" + p.placeId(), Kind.PLACE, p.placeId(), p.link(), "장소", null, Instant.now()));
		}
		assess(ctx, unknown, "UNKNOWN");
		assess(ctx, match, "MATCH");
		assess(ctx, mismatch, "MISMATCH");
		assess(ctx, partial, "MATCH", "UNKNOWN");

		// LLM은 미확인 후보를 먼저 냈지만 서버가 일치 단계 순으로 3곳을 고른다
		Map<String, Object> r = new RecommendationTool(ctx, state, true)
			.submitRecommendations(List.of(item(unknown), item(match), item(mismatch), item(notChecked), item(partial)));

		assertThat(state.accepted()).extracting(a -> a.place().placeId())
			.containsExactly(match.placeId(), partial.placeId(), unknown.placeId());
		assertThat(state.accepted()).extracting(ResearchState.Accepted::fit)
			.containsExactly(PreferenceFit.MATCH, PreferenceFit.PARTIAL, PreferenceFit.UNKNOWN);
		List<String> rejected = (List<String>) r.get("rejected");
		assertThat(rejected).anyMatch(x -> x.startsWith(mismatch.name()) && x.contains("취향과 다름"));
		assertThat(rejected).anyMatch(x -> x.startsWith(notChecked.name()) && x.contains("최대 3곳"));
	}

	@Test
	void noPreferencesMeansNoFit() {
		assertThat(RecommendationTool.fit(List.of())).isEqualTo(PreferenceFit.NOT_CHECKED);
		assertThat(RecommendationTool.fit(List.of("UNKNOWN", "UNKNOWN"))).isEqualTo(PreferenceFit.UNKNOWN);
		assertThat(RecommendationTool.fit(List.of("MATCH", "MISMATCH"))).isEqualTo(PreferenceFit.PARTIAL);
		assertThat(PreferenceFit.rank(null)).isEqualTo(PreferenceFit.rank(PreferenceFit.MATCH));
	}

	static void assess(RunContext ctx, PlaceObservation p, String... verdicts) {
		for (int i = 0; i < verdicts.length; i++) {
			ctx.record(new Observation("assess:" + p.placeId() + ":" + i, Kind.ASSESS, p.placeId(), p.link(), "사진 판단",
					verdicts[i], Instant.now()));
		}
	}

	static Submission.Item item(PlaceObservation p) {
		return new Submission.Item(p.placeId(),
				List.of(new Submission.Reason("약속 장소 근처예요", "CONFIRMED", "place:" + p.placeId())), List.of());
	}

}
