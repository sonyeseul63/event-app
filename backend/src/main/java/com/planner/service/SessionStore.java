package com.planner.service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.planner.config.ClockConfig;
import com.planner.dao.SessionDao;
import com.planner.dao.SessionDao.CandidateRow;
import com.planner.dao.SessionDao.MessageRow;
import com.planner.dao.SessionDao.SessionRow;
import com.planner.domain.Candidate;
import com.planner.domain.ConstraintState;
import com.planner.domain.ConversationMessage;
import com.planner.domain.Enums.MessageRole;
import com.planner.domain.Itinerary;
import com.planner.domain.Session;
import com.planner.service.external.naver.OpeningInfo;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * 세션 저장 (DAO 계층 연계). 활성 세션은 메모리에 캐시하고, 변경할 때마다 DB에 write-through 한다.
 * 서버를 재시작하면 DB에서 다시 읽는다. SSE 이벤트·실행 상태는 저장하지 않는다.
 */
@Service
public class SessionStore {

	private final SessionDao dao;

	private final JsonMapper json;

	private final Clock clock;

	private final Map<String, Session> cache = new ConcurrentHashMap<>();

	public SessionStore(SessionDao dao, JsonMapper json, Clock clock) {
		this.dao = dao;
		this.json = json;
		this.clock = clock;
	}

	@Transactional
	public Session create(Long memberId) {
		Session s = new Session(UUID.randomUUID().toString(), memberId, clock.instant());
		LocalDateTime now = now();
		dao.insertSession(new SessionRow(s.id(), memberId, json.writeValueAsString(s.constraints()), null, 0, now, now));
		cache.put(s.id(), s);
		return s;
	}

	public Optional<Session> find(String sessionId) {
		Session cached = cache.get(sessionId);
		if (cached != null) {
			return Optional.of(cached);
		}
		return dao.findSession(sessionId).map(row -> cache.computeIfAbsent(sessionId, id -> load(row)));
	}

	/** 세션 lock을 잡은 상태에서 호출한다. */
	@Transactional
	public void persist(Session s) {
		LocalDateTime now = now();
		dao.updateSession(new SessionRow(s.id(), s.memberId(), json.writeValueAsString(s.constraints()),
				s.itinerary() == null ? null : json.writeValueAsString(s.itinerary()), s.lastDisplayNo(), null, now));
		for (ConversationMessage m : s.drainUnpersistedMessages()) {
			dao.insertMessage(new MessageRow(m.id(), s.id(), m.role().name(), m.text(),
					json.writeValueAsString(m.candidateIds()), LocalDateTime.ofInstant(m.createdAt(), ClockConfig.SEOUL)));
		}
		for (Candidate c : s.candidates()) {
			OpeningInfo o = s.opening(c.id());
			CandidateRow row = new CandidateRow(s.id(), c.id(), c.category().name(), c.status().name(), c.displayNo(),
					json.writeValueAsString(c), o == null ? null : json.writeValueAsString(o), c.version(), now);
			if (dao.updateCandidate(row) == 0) {
				dao.insertCandidate(row);
			}
		}
	}

	private Session load(SessionRow row) {
		Session s = new Session(row.sessionId(), row.memberId(), row.createdAt().atZone(ClockConfig.SEOUL).toInstant());
		List<ConversationMessage> messages = dao.findMessages(row.sessionId())
			.stream()
			.map(m -> new ConversationMessage(m.messageId(), MessageRole.valueOf(m.role()), m.text(),
					json.readValue(m.candidateIdsJson(), new TypeReference<List<String>>() {
					}), m.createdAt().atZone(ClockConfig.SEOUL).toInstant()))
			.toList();
		Map<String, OpeningInfo> openings = new HashMap<>();
		List<Candidate> candidates = dao.findCandidates(row.sessionId()).stream().map(c -> {
			if (c.openingJson() != null) {
				openings.put(c.candidateId(), json.readValue(c.openingJson(), OpeningInfo.class));
			}
			return json.readValue(c.dataJson(), Candidate.class);
		}).toList();
		s.restore(json.readValue(row.constraintsJson(), ConstraintState.class),
				row.itineraryJson() == null ? null : json.readValue(row.itineraryJson(), Itinerary.class),
				row.lastDisplayNo(), messages, candidates, openings);
		return s;
	}

	/** 테스트용: 메모리 캐시를 비워 DB 복원 경로를 검증한다. */
	public void evictCache() {
		cache.clear();
	}

	private LocalDateTime now() {
		return LocalDateTime.now(clock.withZone(ClockConfig.SEOUL));
	}

}
