package com.planner.service;

/** 409 (실행 중 run, 버전 충돌 등) 또는 422 (잘못된 상태 전이)로 응답할 도메인 오류. */
public class ConflictException extends RuntimeException {

	private final String code;

	private final int status;

	public ConflictException(String code, String message) {
		this(409, code, message);
	}

	public ConflictException(int status, String code, String message) {
		super(message);
		this.code = code;
		this.status = status;
	}

	public String code() {
		return code;
	}

	public int status() {
		return status;
	}

}
