package com.planner.service.external.naver;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.MonthDay;
import java.util.Set;

/**
 * naver_maps 상태 문구를 해석한 결과 (§11.1). 조회 시점(오늘) 기준이며 약속 날짜 기준 정보가 아니다.
 *
 * @param open 다음 개점 시각 ("HH:MM에 영업 시작")
 * @param close 오늘 마감 시각 ("HH:MM에 영업 종료")
 * @param lastOrder 라스트오더 시각. 픽업 마감으로 취급한다
 * @param allDay "24시간 영업"
 * @param closedToday "오늘 휴무" (조회한 날에만 해당)
 * @param yearRound "연중무휴"
 * @param weeklyDaysOff "매주 X요일 휴무"
 * @param datesOff "MM/DD 휴무"
 * @param raw 원문 (해석하지 못한 패턴 추적용)
 */
public record OpeningInfo(LocalTime open, LocalTime close, LocalTime lastOrder, boolean allDay, boolean closedToday,
		boolean yearRound, Set<DayOfWeek> weeklyDaysOff, Set<MonthDay> datesOff, String raw, boolean recognized) {

	public OpeningInfo {
		weeklyDaysOff = Set.copyOf(weeklyDaysOff);
		datesOff = Set.copyOf(datesOff);
	}

	/** 픽업 마감으로 쓸 시각: 라스트오더가 있으면 그것, 없으면 마감. */
	public LocalTime pickupDeadline() {
		return lastOrder != null ? lastOrder : close;
	}

}
