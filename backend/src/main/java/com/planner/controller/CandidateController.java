package com.planner.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.planner.domain.Candidate;
import com.planner.domain.Enums.CandidateStatus;
import com.planner.domain.Session;
import com.planner.dto.BookingCheck;
import com.planner.service.BookingService;
import com.planner.service.SelectionService;
import com.planner.service.SessionService;

/** 후보 선택·결정 (카드 버튼). 대화 연산과 같은 SelectionService를 거친다 (D10). */
@RestController
public class CandidateController {

	private final SessionService sessions;

	private final SelectionService selection;

	private final BookingService booking;

	public CandidateController(SessionService sessions, SelectionService selection, BookingService booking) {
		this.sessions = sessions;
		this.selection = selection;
		this.booking = booking;
	}

	/**
	 * @param status SELECTED | SUGGESTED(선택 취소) | CONFIRMED(결정) | REJECTED(제외)
	 * @param time 결정 시 픽업·예약 시각 HH:mm (선택)
	 * @param userArranged 사용자가 그 시각으로 예약·주문했는지
	 */
	public record SelectionRequest(CandidateStatus status, Long expectedVersion, String time, Boolean userArranged) {
	}

	@PatchMapping("/api/sessions/{sessionId}/candidates/{candidateId}/selection")
	public Map<String, Object> select(@PathVariable String sessionId, @PathVariable String candidateId,
			@RequestBody SelectionRequest body) {
		Session s = sessions.get(sessionId);
		Candidate c = selection.change(s, candidateId, body.status(), body.time(), body.userArranged(),
				body.expectedVersion());
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("candidate", c);
		out.put("itinerary", s.locked(s::itinerary));
		return out;
	}

	/** @param date yyyy-MM-dd (비우면 약속 날짜), partySize 비우면 2명, productName 상품이 여러 개일 때 */
	public record BookingCheckRequest(String date, Integer partySize, String productName) {
	}

	/**
	 * 예약 가능 시간 조회 (§8.4). 선택·결정한 후보만, 요청할 때만 Playwright로 예약 페이지를 읽는다.
	 * 200 관측 결과 / 409 선택되지 않은 후보 / 422 날짜 없음 / 429 분당 한도 초과
	 */
	@PostMapping("/api/sessions/{sessionId}/candidates/{candidateId}/booking-check")
	public BookingCheck bookingCheck(@PathVariable String sessionId, @PathVariable String candidateId,
			@RequestBody(required = false) BookingCheckRequest body) {
		Session s = sessions.get(sessionId);
		BookingCheckRequest b = body == null ? new BookingCheckRequest(null, null, null) : body;
		return booking.check(s, candidateId, b.date(), b.partySize(), b.productName());
	}

}
