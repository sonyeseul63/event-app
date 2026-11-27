package com.planner.domain;

import java.time.Instant;

/** SSE로 보내는 세션 이벤트 (§10.1). seq는 세션 단위로 단조 증가한다. */
public record SessionEvent(long seq, String type, Object data, Instant at) {
}
