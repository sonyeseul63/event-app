package com.planner.service.external;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.planner.domain.Enums.TravelMode;
import com.planner.domain.Place;
import com.planner.service.RouteService;

/** 가까운 거리는 카카오 대중교통 경로가 NO_RESULTS → 도보 경로로 대체한다 (실측 2026-11-27, 약 160m). */
class RouteFallbackTest {

	static class FakeKakao extends KakaoClient {

		final List<TravelMode> calls = new ArrayList<>();

		FakeKakao() {
			super("test", null);
		}

		@Override
		public ToolResult<Route> route(double fromLat, double fromLng, double toLat, double toLng, TravelMode mode) {
			calls.add(mode);
			return mode == TravelMode.TRANSIT ? ToolResult.failure("KAKAO_ROUTE", "ROUTE_NOT_FOUND", "no transit")
					: ToolResult.success("KAKAO_ROUTE", new Route(5, 160, null, TravelMode.WALK));
		}

	}

	@Test
	void shortDistanceFallsBackToWalk() {
		FakeKakao kakao = new FakeKakao();
		RouteService routes = new RouteService(kakao);
		Place a = new Place("꽃집", null, null, 37.4995, 127.0283);
		Place b = new Place("강남역", null, null, 37.4981, 127.0280);

		var leg = routes.travel(a, b, TravelMode.TRANSIT).orElseThrow();
		assertThat(leg.minutes()).isEqualTo(5);
		assertThat(leg.mode()).isEqualTo(TravelMode.WALK);
		assertThat(kakao.calls).containsExactly(TravelMode.TRANSIT, TravelMode.WALK);

		// 같은 구간은 캐시를 재사용한다
		routes.travel(a, b, TravelMode.TRANSIT);
		assertThat(kakao.calls).hasSize(2);
	}

}
