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

	/** 약속 시각은 항상 Asia/Seoul 오프셋으로 둔다. JSON 복원 시 UTC로 바뀌어도 시각 계산이 틀어지지 않게 한다. */
	public static final java.time.ZoneId ZONE = java.time.ZoneId.of("Asia/Seoul");

	public ConstraintState {
		appointmentAt = appointmentAt == null ? null : appointmentAt.atZoneSameInstant(ZONE).toOffsetDateTime();
		categories = List.copyOf(categories);
		preferences = Map.copyOf(preferences);
		hardConstraints = Map.copyOf(hardConstraints);
		excludedPlaces = Map.copyOf(excludedPlaces);
	}

	public static ConstraintState empty() {
		return new ConstraintState(0, null, null, null, null, null, List.of(), Map.of(), Map.of(), Map.of());
	}

}
