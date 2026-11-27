package com.planner.repository;

import java.util.Optional;

import com.planner.domain.Session;

/** 저장소 경계. MVP는 인메모리 구현만 둔다 (D13). 영속 DB가 필요해지면 구현체만 바꾼다. */
public interface SessionRepository {

	Session save(Session session);

	Optional<Session> findById(String sessionId);

}
