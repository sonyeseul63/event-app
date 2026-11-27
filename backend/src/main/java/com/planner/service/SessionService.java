package com.planner.service;

import org.springframework.stereotype.Service;

import com.planner.domain.Session;
import com.planner.dto.SessionSnapshot;

@Service
public class SessionService {

	private final SessionStore store;

	public SessionService(SessionStore store) {
		this.store = store;
	}

	/** 사용자 계정 없이 세션 단위로 계획한다. 세션 ID는 추측할 수 없는 UUID (인증은 MVP 범위 밖, §10) */
	public Session create() {
		return store.create();
	}

	public Session get(String sessionId) {
		return store.find(sessionId).orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "세션을 찾을 수 없습니다."));
	}

	public SessionSnapshot snapshot(String sessionId) {
		Session session = get(sessionId);
		return session.locked(() -> SessionSnapshot.of(session));
	}

}
