package com.planner.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * 세션 집합체. 변경은 반드시 {@link #locked(Supplier)} 안에서 한다.
 * 저장소는 인메모리라 서버를 재시작하면 사라진다 (D13).
 */
public final class Session {

	private final String id;

	private final Instant createdAt;

	private final ReentrantLock lock = new ReentrantLock();

	private ConstraintState constraints = ConstraintState.empty();

	private final List<ConversationMessage> messages = new ArrayList<>();

	private final Map<String, Candidate> candidates = new LinkedHashMap<>();

	private Itinerary itinerary;

	private Run activeRun;

	private long lastSeq;

	public Session(String id, Instant createdAt) {
		this.id = id;
		this.createdAt = createdAt;
	}

	public <T> T locked(Supplier<T> action) {
		lock.lock();
		try {
			return action.get();
		}
		finally {
			lock.unlock();
		}
	}

	public String id() {
		return id;
	}

	public Instant createdAt() {
		return createdAt;
	}

	public ConstraintState constraints() {
		return constraints;
	}

	public void constraints(ConstraintState next) {
		this.constraints = next;
	}

	public List<ConversationMessage> messages() {
		return List.copyOf(messages);
	}

	public void addMessage(ConversationMessage message) {
		messages.add(message);
	}

	public List<Candidate> candidates() {
		return List.copyOf(candidates.values());
	}

	public Candidate candidate(String candidateId) {
		return candidates.get(candidateId);
	}

	public void putCandidate(Candidate candidate) {
		candidates.put(candidate.id(), candidate);
	}

	public Itinerary itinerary() {
		return itinerary;
	}

	public void itinerary(Itinerary next) {
		this.itinerary = next;
	}

	public Run activeRun() {
		return activeRun;
	}

	public void activeRun(Run run) {
		this.activeRun = run;
	}

	public long lastSeq() {
		return lastSeq;
	}

	/** SSE 이벤트 순번. 세션 단위로 단조 증가한다 (§10.1). */
	public long nextSeq() {
		return ++lastSeq;
	}

}
