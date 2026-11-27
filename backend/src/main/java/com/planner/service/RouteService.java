package com.planner.service;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

import com.planner.domain.Enums.TravelMode;
import com.planner.domain.Place;
import com.planner.service.external.KakaoClient;
import com.planner.service.external.ToolResult;
import com.planner.service.itinerary.TravelTimeProvider;

/** 이동시간 (카카오 도보·대중교통). 같은 좌표쌍·모드는 캐시를 재사용한다 (§11). */
@Service
public class RouteService implements TravelTimeProvider {

	private final KakaoClient kakao;

	private final Map<String, ToolResult<KakaoClient.Route>> cache = new ConcurrentHashMap<>();

	public RouteService(KakaoClient kakao) {
		this.kakao = kakao;
	}

	public ToolResult<KakaoClient.Route> route(Place from, Place to, TravelMode mode) {
		if (from == null || to == null || !from.hasLocation() || !to.hasLocation()) {
			return ToolResult.failure("KAKAO_ROUTE", "MISSING_LOCATION", "Coordinates are unknown");
		}
		String key = String.format("%.5f,%.5f>%.5f,%.5f:%s", from.lat(), from.lng(), to.lat(), to.lng(), mode);
		ToolResult<KakaoClient.Route> cached = cache.get(key);
		if (cached != null) {
			return cached;
		}
		ToolResult<KakaoClient.Route> r = kakao.route(from.lat(), from.lng(), to.lat(), to.lng(), mode);
		if (!r.ok() && mode == TravelMode.TRANSIT && "ROUTE_NOT_FOUND".equals(r.error().code())) {
			// 가까운 거리는 카카오 대중교통 경로가 없다(NO_RESULTS). 도보 경로로 다시 조회한다.
			r = kakao.route(from.lat(), from.lng(), to.lat(), to.lng(), TravelMode.WALK);
		}
		if (r.ok() || "ROUTE_NOT_FOUND".equals(r.error().code())) {
			cache.put(key, r);
		}
		return r;
	}

	@Override
	public Optional<Leg> travel(Place from, Place to, TravelMode mode) {
		ToolResult<KakaoClient.Route> r = route(from, to, mode);
		return r.ok() ? Optional.of(new Leg(r.data().minutes(), r.data().sourceUrl(), r.data().mode()))
				: Optional.empty();
	}

}
