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

	/**
	 * 사용자 취향과 사진 판단의 일치 단계 (서버가 판단 결과로 정함, 점수가 아니라 순서용 단계).
	 * 취향을 말하지 않은 카테고리는 null. 사진상 취향과 다른(MISMATCH만 있는) 후보는 저장하지 않는다.
	 */
	public enum PreferenceFit {
		/** 판단한 취향 문장이 모두 MATCH */
		MATCH,
		/** MATCH와 UNKNOWN이 섞임 */
		PARTIAL,
		/** 사진으로 판단할 수 없었음 (모두 UNKNOWN) */
		UNKNOWN,
		/** 사진 판단을 하지 않음 */
		NOT_CHECKED;

		/** 정렬 순서. 작을수록 앞 (null = 취향 없음은 MATCH와 같은 순서) */
		public static int rank(PreferenceFit f) {
			return f == null ? 0 : f.ordinal();
		}

	}

	public enum StepTimeSource {
		COMPUTED, USER_CONFIRMED, APPOINTMENT
	}

}
