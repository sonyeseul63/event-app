package com.planner.repository;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Repository;

import com.planner.domain.Session;

@Repository
public class InMemorySessionRepository implements SessionRepository {

	private final Map<String, Session> sessions = new ConcurrentHashMap<>();

	@Override
	public Session save(Session session) {
		sessions.put(session.id(), session);
		return session;
	}

	@Override
	public Optional<Session> findById(String sessionId) {
		return Optional.ofNullable(sessions.get(sessionId));
	}

}
