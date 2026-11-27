package com.planner.service.itinerary;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import com.planner.domain.Candidate;
import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.Category;
import com.planner.domain.Enums.StepKind;
import com.planner.domain.Enums.StepTimeSource;
import com.planner.domain.Enums.TimeSource;
import com.planner.domain.Enums.TravelMode;
import com.planner.domain.Itinerary;
import com.planner.domain.Place;
import com.planner.service.external.naver.OpeningInfo;

/**
 * 준비 일정 계산 (§11). 결정론적: 같은 입력이면 같은 결과. 약속 시각에서 거꾸로 계산하고,
 * 픽업 순서(최대 2가지)를 비교해 경고가 적고 이동이 짧은 쪽을 채택한다.
 */
public class ItineraryCalculator {

	public static final int DEFAULT_BUFFER_MINUTES = 10;

	private final Clock clock;

	private final int bufferMinutes;

	public ItineraryCalculator(Clock clock) {
		this(clock, DEFAULT_BUFFER_MINUTES);
	}

	public ItineraryCalculator(Clock clock, int bufferMinutes) {
		this.clock = clock;
		this.bufferMinutes = bufferMinutes;
	}

	/**
	 * @param chosen 사용자가 선택·결정한 후보 (카테고리당 1개)
	 * @param openings 후보 id → 영업시간 관측 (없으면 미확인)
	 * @param observedOn 영업시간 문구를 조회한 날짜 (§11.1: 오늘 기준 정보)
	 * @return 약속 시각이 없으면 empty
	 */
	public Optional<Itinerary> compute(ConstraintState c, List<Candidate> chosen,
			java.util.Map<String, OpeningInfo> openings, LocalDate observedOn, TravelTimeProvider travel) {
		if (c.appointmentAt() == null) {
			return Optional.empty();
		}
		TravelMode mode = c.travelMode() != null ? c.travelMode() : TravelMode.TRANSIT;
		Candidate restaurant = chosen.stream().filter(x -> x.category() == Category.RESTAURANT).findFirst().orElse(null);
		Place destination = restaurant != null && restaurant.place().hasLocation() ? restaurant.place() : c.meetingPlace();
		OffsetDateTime arrival = c.appointmentAt();
		StepTimeSource arrivalSource = StepTimeSource.APPOINTMENT;
		if (restaurant != null && restaurant.scheduledTime() != null
				&& restaurant.scheduledTime().source() == TimeSource.USER_CONFIRMED) {
			arrival = at(c.appointmentAt(), restaurant.scheduledTime().value());
			arrivalSource = StepTimeSource.USER_CONFIRMED;
		}
		List<Candidate> pickups = chosen.stream()
			.filter(x -> x.category() == Category.FLOWER || x.category() == Category.CAKE)
			.sorted(Comparator.comparing(Candidate::category))
			.toList();

		List<List<Candidate>> orders = pickups.size() == 2 ? List.of(pickups, List.of(pickups.get(1), pickups.get(0)))
				: List.of(pickups);
		Plan best = null;
		for (List<Candidate> order : orders) {
			Plan p = plan(c, order, openings, observedOn, travel, mode, destination, arrival, arrivalSource, restaurant);
			if (best == null || p.compareTo(best) < 0) {
				best = p;
			}
		}
		return Optional.of(new Itinerary(clock.instant(), c.version(), best.steps, best.partial));
	}

	private Plan plan(ConstraintState c, List<Candidate> order, java.util.Map<String, OpeningInfo> openings,
			LocalDate observedOn, TravelTimeProvider travel, TravelMode mode, Place destination, OffsetDateTime arrival,
			StepTimeSource arrivalSource, Candidate restaurant) {
		List<Itinerary.Step> reversed = new ArrayList<>();
		boolean partial = false;
		int warnings = 0;
		int travelTotal = 0;
		String destName = restaurant != null ? restaurant.place().name()
				: destination != null ? destination.name() : "약속 장소";
		reversed.add(new Itinerary.Step(StepKind.ARRIVE, restaurant != null ? Category.RESTAURANT : null, destName,
				arrival, arrivalSource, List.of(arrivalSource == StepTimeSource.APPOINTMENT ? "약속 시각" : "사용자가 입력한 예약 시각"),
				List.of()));

		OffsetDateTime next = arrival;
		Place nextPlace = destination;
		for (int i = order.size() - 1; i >= 0; i--) {
			Candidate p = order.get(i);
			List<String> basis = new ArrayList<>();
			List<String> warns = new ArrayList<>();
			OffsetDateTime time = null;
			StepTimeSource source = StepTimeSource.COMPUTED;
			Optional<TravelTimeProvider.Leg> leg = legBetween(p.place(), nextPlace, mode, travel);
			if (next != null && leg.isPresent()) {
				travelTotal += leg.get().minutes();
				time = next.minusMinutes(leg.get().minutes() + bufferMinutes);
				basis.add("다음 장소까지 이동 " + leg.get().minutes() + "분 (" + label(leg.get().mode()) + " 추정)");
				basis.add("버퍼 " + bufferMinutes + "분");
			}
			else {
				partial = true;
				warns.add("이동시간 미확인");
			}
			if (p.scheduledTime() != null && p.scheduledTime().source() == TimeSource.USER_CONFIRMED) {
				OffsetDateTime fixed = at(c.appointmentAt(), p.scheduledTime().value());
				if (time != null && fixed.isAfter(time)) {
					warns.add("입력한 시각에 픽업하면 다음 일정에 늦을 수 있음 (권장 " + hhmm(time) + " 이전)");
				}
				time = fixed;
				source = StepTimeSource.USER_CONFIRMED;
				basis.add("사용자가 입력한 시각");
			}
			else if (time != null) {
				time = applyOpening(time, openings.get(p.id()), c.appointmentAt().toLocalDate(), observedOn, basis, warns);
			}
			dayOffWarnings(openings.get(p.id()), c.appointmentAt().toLocalDate(), observedOn, warns);
			warnings += warns.size();
			reversed.add(new Itinerary.Step(StepKind.PICKUP, p.category(), p.place().name(), time, source, basis, warns));
			next = time;
			nextPlace = p.place();
		}

		if (c.origin() != null) {
			Optional<TravelTimeProvider.Leg> leg = legBetween(c.origin(), nextPlace, mode, travel);
			if (next != null && leg.isPresent()) {
				travelTotal += leg.get().minutes();
				reversed.add(new Itinerary.Step(StepKind.DEPART, null, c.origin().name(),
						next.minusMinutes(leg.get().minutes()), StepTimeSource.COMPUTED,
						List.of("이동 " + leg.get().minutes() + "분 (" + label(leg.get().mode()) + " 추정)"), List.of()));
			}
			else {
				partial = true;
				warnings++;
				reversed.add(new Itinerary.Step(StepKind.DEPART, null, c.origin().name(), null, StepTimeSource.COMPUTED,
						List.of(), List.of("이동시간 미확인")));
			}
		}
		List<Itinerary.Step> steps = new ArrayList<>(reversed);
		java.util.Collections.reverse(steps);
		return new Plan(steps, partial, warnings, travelTotal);
	}

	/** 픽업 시각이 마감(라스트오더 포함) 이후면 마감 10분 전으로 앞당긴다. */
	private OffsetDateTime applyOpening(OffsetDateTime time, OpeningInfo o, LocalDate eventDate, LocalDate observedOn,
			List<String> basis, List<String> warns) {
		if (o == null || !o.recognized()) {
			warns.add("영업시간 미확인 — 링크에서 확인");
			return time;
		}
		if (o.allDay()) {
			basis.add("24시간 영업");
			return time;
		}
		LocalTime deadline = o.pickupDeadline();
		if (deadline == null) {
			warns.add("마감 시각 미확인 — 링크에서 확인");
			return time;
		}
		boolean sameDay = eventDate.equals(observedOn);
		basis.add("영업 ~" + deadline + (o.lastOrder() != null ? " (라스트오더)" : "") + (sameDay ? "" : " (오늘 기준)"));
		if (!sameDay) {
			warns.add("오늘 기준 영업시간이며 약속 당일과 다를 수 있음");
		}
		if (time.toLocalTime().isAfter(deadline.minusMinutes(bufferMinutes))) {
			OffsetDateTime earlier = time.with(deadline.minusMinutes(bufferMinutes));
			warns.add("마감 전 픽업을 위해 " + hhmm(earlier) + "로 앞당김");
			return earlier;
		}
		return time;
	}

	private void dayOffWarnings(OpeningInfo o, LocalDate eventDate, LocalDate observedOn, List<String> warns) {
		if (o == null) {
			return;
		}
		if (o.weeklyDaysOff().contains(eventDate.getDayOfWeek())) {
			warns.add("약속일 정기 휴무 가능");
		}
		if (o.datesOff().contains(MonthDay.from(eventDate))) {
			warns.add("약속일 휴무 공지");
		}
		if (o.closedToday() && eventDate.equals(observedOn)) {
			warns.add("오늘 휴무");
		}
	}

	private static Optional<TravelTimeProvider.Leg> legBetween(Place from, Place to, TravelMode mode,
			TravelTimeProvider travel) {
		if (from == null || to == null || !from.hasLocation() || !to.hasLocation()) {
			return Optional.empty();
		}
		return travel.travel(from, to, mode);
	}

	private static OffsetDateTime at(OffsetDateTime day, LocalTime time) {
		return day.with(time);
	}

	private static String hhmm(OffsetDateTime t) {
		return String.format("%02d:%02d", t.getHour(), t.getMinute());
	}

	private static String label(TravelMode mode) {
		return mode == TravelMode.WALK ? "도보" : "대중교통";
	}

	private record Plan(List<Itinerary.Step> steps, boolean partial, int warnings, int travelTotal)
			implements Comparable<Plan> {

		@Override
		public int compareTo(Plan o) {
			if (partial != o.partial) {
				return partial ? 1 : -1;
			}
			if (warnings != o.warnings) {
				return Integer.compare(warnings, o.warnings);
			}
			return Integer.compare(travelTotal, o.travelTotal);
		}

	}

}
