package com.planner.service.itinerary;

import java.util.Optional;

import com.planner.domain.Enums.TravelMode;
import com.planner.domain.Place;

/** 두 장소 사이 이동시간. 경로 Tool 결과(ESTIMATED)만 쓰고 LLM 추정치는 쓰지 않는다 (§11). */
@FunctionalInterface
public interface TravelTimeProvider {

	Optional<Leg> travel(Place from, Place to, TravelMode mode);

	record Leg(int minutes, String sourceUrl) {
	}

}
