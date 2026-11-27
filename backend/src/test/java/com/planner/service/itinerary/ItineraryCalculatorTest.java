package com.planner.service.itinerary;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.planner.domain.Candidate;
import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.CandidateStatus;
import com.planner.domain.Enums.Category;
import com.planner.domain.Enums.StepKind;
import com.planner.domain.Enums.StepTimeSource;
import com.planner.domain.Enums.TimeSource;
import com.planner.domain.Enums.TravelMode;
import com.planner.domain.Itinerary;
import com.planner.domain.Place;
import com.planner.service.external.naver.HoursParser;
import com.planner.service.external.naver.OpeningInfo;

class ItineraryCalculatorTest {

	static final ZoneOffset KST = ZoneOffset.ofHours(9);

	static final OffsetDateTime APPOINTMENT = OffsetDateTime.of(2026, 12, 5, 18, 0, 0, 0, KST); // 토요일

	static final LocalDate OBSERVED = LocalDate.of(2026, 12, 5);

	static final Place ORIGIN = new Place("신촌역", null, null, 1.0, 1.0);

	static final Place MEETING = new Place("강남역", null, null, 9.0, 9.0);

	final ItineraryCalculator calc = new ItineraryCalculator(Clock.fixed(Instant.parse("2026-12-05T00:00:00Z"), KST));

	/** 좌표 차이의 합 × 5분 = 이동시간 (결정론적 가짜 경로). */
	static final TravelTimeProvider FAKE = (a, b, m) -> Optional
		.of(new TravelTimeProvider.Leg((int) (Math.abs(a.lat() - b.lat()) + Math.abs(a.lng() - b.lng())) * 5, null, m));

	static Candidate cand(String id, Category cat, double lat, LocalTime userTime) {
		return new Candidate(id, cat, 1, new Place(id, "https://map.naver.com/" + id, null, lat, lat), null, List.of(),
				List.of(), null, CandidateStatus.SELECTED,
				userTime == null ? null : new Candidate.ScheduledTime(userTime, TimeSource.USER_CONFIRMED), 1, 1, null);
	}

	static ConstraintState constraints(Place origin) {
		return new ConstraintState(3, "생일", APPOINTMENT, origin, MEETING, TravelMode.TRANSIT, List.of(), Map.of(),
				Map.of(), Map.of());
	}

	static OpeningInfo closesAt(String hhmm) {
		return HoursParser.parse(hhmm + "에 영업 종료", "영업 중", null, null);
	}

	@Test
	void noAppointmentNoItinerary() {
		assertThat(calc.compute(ConstraintState.empty(), List.of(), Map.of(), OBSERVED, FAKE)).isEmpty();
	}

	@Test
	void backwardScheduleWithBufferAndShorterOrder() {
		// 꽃(lat 2) 케이크(lat 8). 출발 1 → 2 → 8 → 강남 9 순서가 이동이 짧다
		var flower = cand("flower", Category.FLOWER, 2, null);
		var cake = cand("cake", Category.CAKE, 8, null);
		Itinerary it = calc.compute(constraints(ORIGIN), List.of(flower, cake),
				Map.of("flower", closesAt("21:00"), "cake", closesAt("22:00")), OBSERVED, FAKE).orElseThrow();
		assertThat(it.partial()).isFalse();
		assertThat(it.steps()).extracting(Itinerary.Step::kind)
			.containsExactly(StepKind.DEPART, StepKind.PICKUP, StepKind.PICKUP, StepKind.ARRIVE);
		assertThat(it.steps()).extracting(Itinerary.Step::placeName).containsExactly("신촌역", "flower", "cake", "강남역");
		// 케이크: 18:00 - 이동 10분 - 버퍼 10 = 17:40 / 꽃: 17:40 - 60 - 10 = 16:30 / 출발: 16:30 - 10 = 16:20
		assertThat(it.steps().get(2).time().toLocalTime()).isEqualTo(LocalTime.of(17, 40));
		assertThat(it.steps().get(1).time().toLocalTime()).isEqualTo(LocalTime.of(16, 30));
		assertThat(it.steps().get(0).time().toLocalTime()).isEqualTo(LocalTime.of(16, 20));
		assertThat(it.steps().get(3).timeSource()).isEqualTo(StepTimeSource.APPOINTMENT);
	}

	@Test
	void pickupAfterCloseIsMovedEarlierWithWarning() {
		var cake = cand("cake", Category.CAKE, 8, null);
		Itinerary it = calc.compute(constraints(null), List.of(cake), Map.of("cake", closesAt("17:00")), OBSERVED, FAKE)
			.orElseThrow();
		Itinerary.Step pickup = it.steps().get(0);
		assertThat(pickup.time().toLocalTime()).isEqualTo(LocalTime.of(16, 50));
		assertThat(pickup.warnings()).anyMatch(w -> w.contains("16:50로 앞당김"));
	}

	@Test
	void userConfirmedTimeIsFixedPointAndConflictIsWarned() {
		var cake = cand("cake", Category.CAKE, 8, LocalTime.of(17, 55));
		Itinerary it = calc.compute(constraints(null), List.of(cake), Map.of("cake", closesAt("22:00")), OBSERVED, FAKE)
			.orElseThrow();
		Itinerary.Step pickup = it.steps().get(0);
		assertThat(pickup.time().toLocalTime()).isEqualTo(LocalTime.of(17, 55));
		assertThat(pickup.timeSource()).isEqualTo(StepTimeSource.USER_CONFIRMED);
		assertThat(pickup.warnings()).anyMatch(w -> w.contains("늦을 수 있음"));
	}

	@Test
	void missingTravelMakesPartialWithoutInventedNumbers() {
		var cake = cand("cake", Category.CAKE, 8, null);
		Itinerary it = calc.compute(constraints(ORIGIN), List.of(cake), Map.of(), OBSERVED, (a, b, m) -> Optional.empty())
			.orElseThrow();
		assertThat(it.partial()).isTrue();
		assertThat(it.steps().get(1).time()).isNull();
		assertThat(it.steps().get(1).warnings()).contains("이동시간 미확인");
	}

	@Test
	void differentObservationDayAndWeeklyDayOffAreWarned() {
		var flower = cand("flower", Category.FLOWER, 8, null);
		OpeningInfo saturdayOff = HoursParser.parse("매주 토요일 휴무", null, null, null);
		Itinerary it = calc.compute(constraints(null), List.of(flower), Map.of("flower", saturdayOff),
				LocalDate.of(2026, 11, 27), FAKE)
			.orElseThrow();
		assertThat(it.steps().get(0).warnings()).contains("약속일 정기 휴무 가능");
	}

	@Test
	void restaurantUserTimeOverridesAppointment() {
		var restaurant = cand("rest", Category.RESTAURANT, 9, LocalTime.of(18, 30));
		Itinerary it = calc.compute(constraints(null), List.of(restaurant), Map.of(), OBSERVED, FAKE).orElseThrow();
		Itinerary.Step arrive = it.steps().get(it.steps().size() - 1);
		assertThat(arrive.time().toLocalTime()).isEqualTo(LocalTime.of(18, 30));
		assertThat(arrive.timeSource()).isEqualTo(StepTimeSource.USER_CONFIRMED);
	}

}
