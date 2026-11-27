package com.planner.service.external;

import java.time.Instant;

/**
 * 모든 Tool 어댑터의 공통 결과 (§8.1). 예외를 LLM에 그대로 넘기지 않는다.
 */
public record ToolResult<T>(boolean ok, T data, ToolError error, String source, Instant checkedAt) {

	public record ToolError(String code, String message) {
	}

	public static <T> ToolResult<T> success(String source, T data) {
		return new ToolResult<>(true, data, null, source, Instant.now());
	}

	public static <T> ToolResult<T> failure(String source, String code, String message) {
		return new ToolResult<>(false, null, new ToolError(code, message), source, Instant.now());
	}

}
