package com.planner.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import com.planner.service.external.naver.OpeningInfo;

/**
 * 세션 집합체. 변경은 반드시 {@link #locked(Supplier)} 안에서 하고, 변경 후 SessionStore.persist로 DB에 반영한다.
 * 조건·메시지·후보·일정은 DB(MyBatis)에 저장하고, 실행 중 상태·SSE 이벤트·경로 캐시는 메모리에만 둔다.
 */
public final class Session {

	public static final int MAX_EVENTS = 500;

	private final String id;

	private final Long memberId;

	private final Instant createdAt;

	/** DB에 이미 저장된 메시지 수. persist 때 새 메시지만 insert한다. */
	private int persistedMessages;

	private final ReentrantLock lock = new ReentrantLock();

	private ConstraintState constraints = ConstraintState.empty();

	private final List<ConversationMessage> messages = new ArrayList<>();

	private final Map<String, Candidate> candidates = new LinkedHashMap<>();

	/** 후보 id → 영업시간 관측 원본 (일정 계산용, 화면에는 Candidate.openingHours로 노출). */
	private final Map<String, OpeningInfo> openings = new HashMap<>();

	private LocalDate openingsObservedOn;

	/** 경로 결과 캐시 (같은 좌표쌍·모드 재사용, §11). */
	private final Map<String, Integer> routeCache = new HashMap<>();

	private final Map<String, String> clientRequests = new HashMap<>();

	private final List<SessionEvent> events = new ArrayList<>();

	private Itinerary itinerary;

	private Run activeRun;

	private long lastSeq;

	private int lastDisplayNo;

	public Session(String id, Long memberId, Instant createdAt) {
		this.id = id;
		this.memberId = memberId;
		this.createdAt = createdAt;
	}

	/** DB에서 복원할 때만 쓴다. */
	public void restore(ConstraintState constraints, Itinerary itinerary, int lastDisplayNo,
			List<ConversationMessage> messages, List<Candidate> candidates, Map<String, OpeningInfo> openings) {
		this.constraints = constraints;
		this.itinerary = itinerary;
		this.lastDisplayNo = lastDisplayNo;
		this.messages.addAll(messages);
		this.persistedMessages = messages.size();
		candidates.forEach(c -> this.candidates.put(c.id(), c));
		this.openings.putAll(openings);
	}

	public Long memberId() {
		return memberId;
	}

	public int lastDisplayNo() {
		return lastDisplayNo;
	}

	/** 아직 DB에 저장하지 않은 메시지를 돌려주고 저장된 것으로 표시한다. */
	public List<ConversationMessage> drainUnpersistedMessages() {
		List<ConversationMessage> fresh = List.copyOf(messages.subList(persistedMessages, messages.size()));
		persistedMessages = messages.size();
		return fresh;
	}

	public OpeningInfo opening(String candidateId) {
		return openings.get(candidateId);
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

	public int nextDisplayNo() {
		return ++lastDisplayNo;
	}

	public Map<String, OpeningInfo> openings() {
		return Map.copyOf(openings);
	}

	public void putOpening(String candidateId, OpeningInfo info, LocalDate observedOn) {
		openings.put(candidateId, info);
		openingsObservedOn = observedOn;
	}

	public LocalDate openingsObservedOn() {
		return openingsObservedOn;
	}

	public Map<String, Integer> routeCache() {
		return routeCache;
	}

	public Map<String, String> clientRequests() {
		return clientRequests;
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

	/** 이벤트를 기록하고 반환한다. 최근 {@value #MAX_EVENTS}개만 재생용으로 보관한다. */
	public SessionEvent record(String type, Object data, Instant at) {
		SessionEvent e = new SessionEvent(++lastSeq, type, data, at);
		events.add(e);
		if (events.size() > MAX_EVENTS) {
			events.remove(0);
		}
		return e;
	}

	public List<SessionEvent> eventsAfter(long seq) {
		return events.stream().filter(e -> e.seq() > seq).toList();
	}

}
