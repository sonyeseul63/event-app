package com.planner.service;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.planner.domain.Session;
import com.planner.domain.SessionEvent;

/**
 * SSE 이벤트 허브 (§10.1). 이벤트는 세션에 순번과 함께 기록하고, 재연결 시 Last-Event-ID 이후를 재생한다.
 * 연결이 끊긴 것은 run 실패가 아니다.
 */
@Service
public class EventService {

	private final Clock clock;

	private final Map<String, List<SseEmitter>> emitters = new ConcurrentHashMap<>();

	public EventService(Clock clock) {
		this.clock = clock;
	}

	public SessionEvent publish(Session session, String type, Object data) {
		SessionEvent e = session.locked(() -> session.record(type, data, clock.instant()));
		for (SseEmitter emitter : emitters.getOrDefault(session.id(), List.of())) {
			send(session.id(), emitter, e);
		}
		return e;
	}

	public SseEmitter subscribe(Session session, long lastEventId) {
		SseEmitter emitter = new SseEmitter(0L);
		List<SseEmitter> list = emitters.computeIfAbsent(session.id(), k -> new CopyOnWriteArrayList<>());
		list.add(emitter);
		emitter.onCompletion(() -> list.remove(emitter));
		emitter.onTimeout(() -> list.remove(emitter));
		emitter.onError(t -> list.remove(emitter));
		for (SessionEvent e : session.locked(() -> session.eventsAfter(lastEventId))) {
			send(session.id(), emitter, e);
		}
		return emitter;
	}

	private void send(String sessionId, SseEmitter emitter, SessionEvent e) {
		try {
			emitter.send(SseEmitter.event()
				.id(String.valueOf(e.seq()))
				.name(e.type())
				.data(Map.of("seq", e.seq(), "data", e.data() == null ? Map.of() : e.data(), "at", e.at().toString()),
						MediaType.APPLICATION_JSON));
		}
		catch (IOException | IllegalStateException ex) {
			emitters.getOrDefault(sessionId, List.of()).remove(emitter);
		}
	}

}
