package com.planner.service.external.naver;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.MonthDay;

import org.junit.jupiter.api.Test;

/** P0에서 실측한 naver_maps 문구 패턴 (§11.1). */
class HoursParserTest {

	@Test
	void closeTime() {
		OpeningInfo o = HoursParser.parse("20:00에 영업 종료", "영업 중", null, null);
		assertThat(o.close()).isEqualTo(LocalTime.of(20, 0));
		assertThat(o.pickupDeadline()).isEqualTo(LocalTime.of(20, 0));
		assertThat(o.recognized()).isTrue();
	}

	@Test
	void lastOrderIsPickupDeadline() {
		OpeningInfo o = HoursParser.parse("21:30에 라스트오더", "영업 중", null, null);
		assertThat(o.lastOrder()).isEqualTo(LocalTime.of(21, 30));
		assertThat(o.pickupDeadline()).isEqualTo(LocalTime.of(21, 30));
	}

	@Test
	void openTime() {
		assertThat(HoursParser.parse("10:00에 영업 시작", null, null, null).open()).isEqualTo(LocalTime.of(10, 0));
	}

	@Test
	void weeklyAndDateDaysOff() {
		assertThat(HoursParser.parse("매주 금요일 휴무", null, null, null).weeklyDaysOff())
			.containsExactly(DayOfWeek.FRIDAY);
		assertThat(HoursParser.parse("매주 일요일, 월요일 휴무", null, null, null).weeklyDaysOff())
			.containsExactlyInAnyOrder(DayOfWeek.SUNDAY, DayOfWeek.MONDAY);
		assertThat(HoursParser.parse("11/27 휴무", "오늘 휴무", null, null).datesOff())
			.containsExactly(MonthDay.of(11, 27));
		assertThat(HoursParser.parse("11/27 휴무", "오늘 휴무", null, null).closedToday()).isTrue();
	}

	@Test
	void allDayAndYearRound() {
		assertThat(HoursParser.parse(null, "24시간 영업", null, null).allDay()).isTrue();
		OpeningInfo y = HoursParser.parse("연중무휴", "영업 중", null, null);
		assertThat(y.yearRound()).isTrue();
		assertThat(y.close()).isNull();
	}

	@Test
	void unknownPatternIsNotRecognized() {
		OpeningInfo o = HoursParser.parse(null, null, null, null);
		assertThat(o.recognized()).isFalse();
		assertThat(o.pickupDeadline()).isNull();
	}

}
