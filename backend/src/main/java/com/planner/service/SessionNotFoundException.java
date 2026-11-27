package com.planner.service;

public class SessionNotFoundException extends RuntimeException {

	public SessionNotFoundException(String sessionId) {
		super("Session not found: " + sessionId);
	}

}
