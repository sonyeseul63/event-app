package com.planner.service;

import java.time.Clock;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.planner.api.dto.SessionSnapshot;
import com.planner.domain.Session;
import com.planner.repository.SessionRepository;

@Service
public class SessionService {

	private final SessionRepository repository;

	private final Clock clock;

	public SessionService(SessionRepository repository, Clock clock) {
		this.repository = repository;
		this.clock = clock;
	}

	public Session create() {
		// 세션 ID는 추측할 수 없는 UUID (인증은 MVP 범위 밖, §10)
		return repository.save(new Session(UUID.randomUUID().toString(), clock.instant()));
	}

	public Session get(String sessionId) {
		return repository.findById(sessionId).orElseThrow(() -> new SessionNotFoundException(sessionId));
	}

	public SessionSnapshot snapshot(String sessionId) {
		Session session = get(sessionId);
		return session.locked(() -> SessionSnapshot.of(session));
	}

}
