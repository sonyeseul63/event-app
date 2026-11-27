package com.planner.domain;

import java.time.LocalTime;
import java.util.List;

import com.planner.domain.Enums.Basis;
import com.planner.domain.Enums.CandidateStatus;
import com.planner.domain.Enums.PreferenceFit;
import com.planner.domain.Enums.Category;
import com.planner.domain.Enums.TimeSource;

/**
 * 추천 후보. 불변 record이며 상태가 바뀌면 version을 올린 새 값으로 교체한다.
 * id는 "{CATEGORY}-{placeId}"로 같은 장소를 다시 찾아도 중복되지 않는다. displayNo는 세션 내 고유 번호.
 */
public record Candidate(String id, Category category, int displayNo, Place place, String bookingLink,
		List<Reason> reasons, List<String> notes, OpeningHours openingHours, CandidateStatus status,
		ScheduledTime scheduledTime, long evaluatedConstraintVersion, long version, PreferenceFit preferenceFit) {

	public Candidate {
		reasons = List.copyOf(reasons);
		notes = List.copyOf(notes);
	}

	public static String idOf(Category category, String placeId) {
		return category.name() + "-" + placeId;
	}

	/** naver_maps 상태 문구에서 해석한 영업시간 (§11.1). open/close 중 하나만 알 수 있는 경우가 많다. */
	public record OpeningHours(LocalTime open, LocalTime close, String raw, Basis basis, Evidence evidence) {
	}

	/** 사용자가 입력한 시각(USER_CONFIRMED)은 시스템이 검증한 사실이 아니라 사용자가 표시한 값이다. */
	public record ScheduledTime(LocalTime value, TimeSource source) {
	}

	public boolean chosen() {
		return status == CandidateStatus.SELECTED || status == CandidateStatus.CONFIRMED
				|| status == CandidateStatus.NEEDS_REVIEW;
	}

	public Candidate withStatus(CandidateStatus newStatus, ScheduledTime newTime) {
		return new Candidate(id, category, displayNo, place, bookingLink, reasons, notes, openingHours, newStatus,
				newTime, evaluatedConstraintVersion, version + 1, preferenceFit);
	}

	public Candidate refreshed(List<Reason> newReasons, List<String> newNotes, OpeningHours hours,
			long constraintVersion, PreferenceFit fit) {
		CandidateStatus next = status == CandidateStatus.NEEDS_REVIEW ? CandidateStatus.SELECTED : status;
		return new Candidate(id, category, displayNo, place, bookingLink, newReasons, newNotes, hours, next,
				scheduledTime, constraintVersion, version + 1, fit);
	}

}
