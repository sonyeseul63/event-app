package com.planner.domain;

import java.time.LocalTime;
import java.util.List;

import com.planner.domain.Enums.Basis;
import com.planner.domain.Enums.CandidateStatus;
import com.planner.domain.Enums.Category;
import com.planner.domain.Enums.TimeSource;

/**
 * 추천 후보. 불변 record이며 상태가 바뀌면 version을 올린 새 값으로 교체한다.
 */
public record Candidate(String id, Category category, int displayNo, Place place, List<Reason> reasons,
		List<String> notes, OpeningHours openingHours, CandidateStatus status, ScheduledTime scheduledTime,
		long evaluatedConstraintVersion, long version) {

	public Candidate {
		reasons = List.copyOf(reasons);
		notes = List.copyOf(notes);
	}

	/** naver_maps 상태 문구에서 해석한 영업시간 (§11.1). open/close 중 하나만 알 수 있는 경우가 많다. */
	public record OpeningHours(LocalTime open, LocalTime close, Basis basis, Evidence evidence) {
	}

	/** 사용자가 입력한 시각(USER_CONFIRMED)은 시스템이 검증한 사실이 아니라 사용자가 표시한 값이다. */
	public record ScheduledTime(LocalTime value, TimeSource source) {
	}

	public Candidate withStatus(CandidateStatus newStatus, ScheduledTime newTime) {
		return new Candidate(id, category, displayNo, place, reasons, notes, openingHours, newStatus, newTime,
				evaluatedConstraintVersion, version + 1);
	}

}
