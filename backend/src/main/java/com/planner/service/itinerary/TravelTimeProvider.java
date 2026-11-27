package com.planner.service.itinerary;

import java.util.Optional;

import com.planner.domain.Enums.TravelMode;
import com.planner.domain.Place;

/** 두 장소 사이 이동시간. 경로 Tool 결과(ESTIMATED)만 쓰고 LLM 추정치는 쓰지 않는다 (§11). */
@FunctionalInterface
public interface TravelTimeProvider {

	Optional<Leg> travel(Place from, Place to, TravelMode mode);

	/** @param mode 실제로 쓴 이동수단 (대중교통 경로가 없는 짧은 거리는 도보로 대체될 수 있다) */
	record Leg(int minutes, String sourceUrl, TravelMode mode) {
	}

}
