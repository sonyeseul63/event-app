package com.planner.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.planner.service.MessageService;

/**
 * 사용자 메시지 수신 (Client 역할, F1201). 202로 즉시 응답하고 처리 흐름은 planner가 백그라운드에서 진행한다.
 * 진행 상황과 최종 응답은 GET /api/sessions/{id}/events (SSE)로 받는다.
 */
@RestController
public class MessageController {

	private final MessageService messages;

	public MessageController(MessageService messages) {
		this.messages = messages;
	}

	public record MessageRequest(String clientRequestId, String text) {
	}

	@PostMapping("/api/sessions/{sessionId}/messages")
	public ResponseEntity<Map<String, String>> send(@PathVariable String sessionId, @RequestBody MessageRequest body) {
		MessageService.Accepted a = messages.submit(sessionId, body.clientRequestId(), body.text());
		return ResponseEntity.status(a.duplicate() ? HttpStatus.OK : HttpStatus.ACCEPTED)
			.body(Map.of("messageId", a.messageId(), "runId", a.runId()));
	}

	@PostMapping("/api/runs/{runId}/cancel")
	public ResponseEntity<Map<String, String>> cancel(@PathVariable String runId) {
		messages.cancel(runId);
		return ResponseEntity.accepted().body(Map.of("runId", runId, "status", "CANCEL_REQUESTED"));
	}

}
