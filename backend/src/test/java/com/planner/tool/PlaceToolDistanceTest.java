package com.planner.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.Category;
import com.planner.domain.Geo;
import com.planner.domain.Place;
import com.planner.planner.ResearchState;
import com.planner.planner.RunContext;
import com.planner.service.PlaceSearchService;
import com.planner.service.external.FixtureSerpApiClient;

/** 위치 규칙: 검색 중심에서 반경 밖 결과는 서버가 버리고, 남은 결과에는 약속 장소까지 거리를 붙인다. */
class PlaceToolDistanceTest {

	static final Place GANGNAM = new Place("강남역", null, "서울 강남구 역삼동 858", 37.4979, 127.0276);

	static final Place SINCHON = new Place("신촌역", null, "서울 서대문구 창천동", 37.5552, 126.9368);

	static PlaceTool tool(Place center, int radius, ResearchState state) {
		RunContext ctx = new RunContext("r1", "s1", ConstraintState.empty(), Clock.systemUTC(), Duration.ofSeconds(60),
				(c, l) -> {
				});
		return new PlaceTool(new PlaceSearchService(new FixtureSerpApiClient(), null), ctx, state, center, radius, GANGNAM, 8);
	}

	@Test
	@SuppressWarnings("unchecked")
	void nearbyResultsKeepDistanceToMeetingPlace() {
		ResearchState state = new ResearchState(Category.CAKE, Set.of());
		Map<String, Object> r = tool(GANGNAM, 2_500, state).findPlaces("강남역 케이크");
		List<Map<String, Object>> places = (List<Map<String, Object>>) r.get("places");
		assertThat(places).isNotEmpty();
		assertThat(places).allSatisfy(p -> assertThat((Integer) p.get("distanceToMeetingM")).isLessThanOrEqualTo(2_500));
		assertThat(state.queries()).containsExactly("강남역 케이크");
	}

	@Test
	void resultsOutsideRadiusAreDroppedWithHint() {
		// 강남역 fixture 결과를 신촌역 중심 2.5km로 거르면 모두 반경 밖 (직선 약 10km)
		Map<String, Object> r = tool(SINCHON, 2_500, new ResearchState(Category.CAKE, Set.of())).findPlaces("신촌 케이크");
		assertThat((List<?>) r.get("places")).isEmpty();
		assertThat((String) r.get("excludedTooFar")).contains("2500m 초과");
		assertThat((String) r.get("hint")).contains("다시 검색");
	}

	@Test
	void geoHelpers() {
		assertThat(Geo.meters(GANGNAM, SINCHON)).isBetween(9_000, 11_000);
		assertThat(Geo.meters(GANGNAM, new Place("x", null, null, null, null))).isNull();
		assertThat(Geo.areaNames("서울 강남구 역삼동 858")).containsExactly("강남구", "역삼동");
		assertThat(Geo.areaNames("서울 강남구 강남대로 396")).containsExactly("강남구");
		assertThat(Geo.areaNames(null)).isEmpty();
	}

}
