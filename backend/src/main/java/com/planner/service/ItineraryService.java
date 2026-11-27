package com.planner.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

import org.springframework.stereotype.Service;

import com.planner.config.ClockConfig;
import com.planner.domain.Candidate;
import com.planner.domain.Itinerary;
import com.planner.domain.Session;
import com.planner.service.itinerary.ItineraryCalculator;

/** 선택·결정한 후보와 조건으로 준비 일정을 다시 계산한다 (§11). 세션 lock 안에서 호출한다. */
@Service
public class ItineraryService {

	private final ItineraryCalculator calculator;

	private final RouteService routes;

	private final Clock clock;

	public ItineraryService(ItineraryCalculator calculator, RouteService routes, Clock clock) {
		this.calculator = calculator;
		this.routes = routes;
		this.clock = clock;
	}

	public Itinerary recompute(Session s) {
		List<Candidate> chosen = s.candidates().stream().filter(Candidate::chosen).toList();
		LocalDate observed = s.openingsObservedOn() != null ? s.openingsObservedOn()
				: LocalDate.now(clock.withZone(ClockConfig.SEOUL));
		Itinerary it = calculator.compute(s.constraints(), chosen, s.openings(), observed, routes).orElse(null);
		s.itinerary(it);
		return it;
	}

}
