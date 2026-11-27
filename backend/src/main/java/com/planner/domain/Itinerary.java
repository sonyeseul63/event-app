package com.planner.domain;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import com.planner.domain.Enums.Category;
import com.planner.domain.Enums.StepKind;
import com.planner.domain.Enums.StepTimeSource;

/** 서버가 결정론적으로 계산한 준비 일정 (§11). LLM은 시각을 계산하지 않는다. */
public record Itinerary(Instant computedAt, long constraintVersion, List<Step> steps, boolean partial) {

	public Itinerary {
		steps = List.copyOf(steps);
	}

	public record Step(StepKind kind, Category category, String placeName, OffsetDateTime time,
			StepTimeSource timeSource, List<String> basis, List<String> warnings) {

		public Step {
			time = time == null ? null : time.atZoneSameInstant(ConstraintState.ZONE).toOffsetDateTime();
			basis = List.copyOf(basis);
			warnings = List.copyOf(warnings);
		}

	}

}
