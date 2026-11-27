package com.planner.api.dto;

import java.util.List;

import com.planner.domain.Candidate;
import com.planner.domain.ConstraintState;
import com.planner.domain.ConversationMessage;
import com.planner.domain.Itinerary;
import com.planner.domain.Run;
import com.planner.domain.Session;

/** GET /api/sessions/{sid} 응답. lastSeq 이후 SSE 이벤트를 재생하면 상태가 이어진다 (§10.1). */
public record SessionSnapshot(String sessionId, ConstraintState constraints, List<ConversationMessage> messages,
		List<Candidate> candidates, Itinerary itinerary, Run activeRun, long lastSeq) {

	public static SessionSnapshot of(Session session) {
		return new SessionSnapshot(session.id(), session.constraints(), session.messages(), session.candidates(),
				session.itinerary(), session.activeRun(), session.lastSeq());
	}

}
