package com.planner.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.planner.dto.SessionSnapshot;
import com.planner.service.SessionService;

@RestController
@RequestMapping("/api/sessions")
public class SessionController {

	private final SessionService sessions;

	public SessionController(SessionService sessions) {
		this.sessions = sessions;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public Map<String, String> create() {
		return Map.of("sessionId", sessions.create().id());
	}

	@GetMapping("/{sessionId}")
	public SessionSnapshot snapshot(@PathVariable String sessionId) {
		return sessions.snapshot(sessionId);
	}

}
