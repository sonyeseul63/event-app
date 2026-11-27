package com.planner.controller;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.planner.service.EventService;
import com.planner.service.SessionService;

/**
 * 세션 이벤트 스트림 (SSE). run 진행 문구, 후보·조건·일정 변경, 최종 메시지를 한 스트림으로 보낸다.
 * 재연결 시 Last-Event-ID 이후 이벤트를 재생한다.
 */
@RestController
public class EventController {

	private final SessionService sessions;

	private final EventService events;

	public EventController(SessionService sessions, EventService events) {
		this.sessions = sessions;
		this.events = events;
	}

	@GetMapping(path = "/api/sessions/{sessionId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public SseEmitter stream(@PathVariable String sessionId,
			@RequestHeader(name = "Last-Event-ID", required = false) Long lastEventId) {
		return events.subscribe(sessions.get(sessionId), lastEventId == null ? 0 : lastEventId);
	}

}
