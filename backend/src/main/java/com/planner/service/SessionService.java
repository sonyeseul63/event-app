package com.planner.service;

import org.springframework.stereotype.Service;

import com.planner.domain.Session;
import com.planner.dto.SessionSnapshot;

@Service
public class SessionService {

	private final SessionStore store;

	private final MemberService members;

	public SessionService(SessionStore store, MemberService members) {
		this.store = store;
		this.members = members;
	}

	/** @param memberId 선택. 있으면 회원 정보 Tool이 출발지·취향 기본값으로 쓴다 */
	public Session create(Long memberId) {
		if (memberId != null) {
			members.get(memberId);
		}
		// 세션 ID는 추측할 수 없는 UUID (인증은 MVP 범위 밖, §10)
		return store.create(memberId);
	}

	public Session get(String sessionId) {
		return store.find(sessionId).orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "세션을 찾을 수 없습니다."));
	}

	public SessionSnapshot snapshot(String sessionId) {
		Session session = get(sessionId);
		return session.locked(() -> SessionSnapshot.of(session));
	}

}
