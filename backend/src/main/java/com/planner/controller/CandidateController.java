package com.planner.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.planner.domain.Candidate;
import com.planner.domain.Enums.CandidateStatus;
import com.planner.domain.Session;
import com.planner.service.NotFoundException;
import com.planner.service.SelectionService;
import com.planner.service.SessionService;

/** 후보 선택·결정 (카드 버튼). 대화 연산과 같은 SelectionService를 거친다 (D10). */
@RestController
public class CandidateController {

	private final SessionService sessions;

	private final SelectionService selection;

	public CandidateController(SessionService sessions, SelectionService selection) {
		this.sessions = sessions;
		this.selection = selection;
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

	/** 예약 가능 시간 조회 (§8.4). Playwright 조회(V7)는 아직 구현 전이라 예약 링크만 안내한다. */
	@PostMapping("/api/sessions/{sessionId}/candidates/{candidateId}/booking-check")
	public ResponseEntity<Map<String, Object>> bookingCheck(@PathVariable String sessionId,
			@PathVariable String candidateId) {
		Session s = sessions.get(sessionId);
		Candidate c = s.locked(() -> s.candidate(candidateId));
		if (c == null) {
			throw new NotFoundException("CANDIDATE_NOT_FOUND", "후보를 찾을 수 없습니다.");
		}
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("code", "NOT_IMPLEMENTED");
		out.put("message", "예약 가능 시간 자동 조회는 준비 중입니다. 예약 페이지에서 확인해 주세요.");
		out.put("bookingLink", c.bookingLink());
		return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).body(out);
	}

}
