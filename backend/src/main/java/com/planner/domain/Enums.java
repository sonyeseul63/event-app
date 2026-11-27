package com.planner.domain;

/** 명세 §6.1 상태 값. 하나의 파일에 모아 둔다. */
public final class Enums {

	private Enums() {
	}

	public enum Category {
		FLOWER, CAKE, RESTAURANT
	}

	/** 이유의 근거 종류: 출처 확인 사실 | 사진·리뷰 판단 | 추정치. */
	public enum Basis {
		CONFIRMED, INFERRED, ESTIMATED
	}

	public enum CandidateStatus {
		SUGGESTED, SELECTED, CONFIRMED, NEEDS_REVIEW, REJECTED
	}

	public enum TimeSource {
		SUGGESTED, USER_CONFIRMED
	}

	public enum TravelMode {
		WALK, TRANSIT
	}

	public enum RunStatus {
		RUNNING, SUCCEEDED, PARTIAL, FAILED, CANCELLED
	}

	public enum MessageRole {
		USER, ASSISTANT
	}

	public enum StepKind {
		DEPART, PICKUP, ARRIVE
	}

	public enum StepTimeSource {
		COMPUTED, USER_CONFIRMED, APPOINTMENT
	}

}
