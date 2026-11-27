package com.planner.domain;

import java.time.Instant;

import com.planner.domain.Enums.RunStatus;

/** 메시지 1건에 대한 Agent 실행. traceId로 Langfuse trace와 연결한다. */
public record Run(String runId, String sessionId, String messageId, RunStatus status, Instant startedAt,
		Instant endedAt, String traceId) {
}
