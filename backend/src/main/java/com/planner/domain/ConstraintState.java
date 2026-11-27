package com.planner.domain;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import com.planner.domain.Enums.Category;
import com.planner.domain.Enums.TravelMode;

/**
 * 대화로만 쌓이는 제약 조건 (§7.2). 변경할 때마다 version이 1 오른다.
 * preferences/hardConstraints의 키는 카테고리 이름 또는 "COMMON".
 */
public record ConstraintState(long version, String purpose, OffsetDateTime appointmentAt, Place origin,
		Place meetingPlace, TravelMode travelMode, List<Category> categories, Map<String, List<String>> preferences,
		Map<String, List<String>> hardConstraints, Map<Category, List<String>> excludedPlaces) {

	public static final String COMMON = "COMMON";

	public ConstraintState {
		categories = List.copyOf(categories);
		preferences = Map.copyOf(preferences);
		hardConstraints = Map.copyOf(hardConstraints);
		excludedPlaces = Map.copyOf(excludedPlaces);
	}

	public static ConstraintState empty() {
		return new ConstraintState(0, null, null, null, null, null, List.of(), Map.of(), Map.of(), Map.of());
	}

}
