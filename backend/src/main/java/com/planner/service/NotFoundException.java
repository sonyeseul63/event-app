package com.planner.service;

/** 404로 응답할 도메인 오류. code는 클라이언트가 분기에 쓰는 값이다. */
public class NotFoundException extends RuntimeException {

	private final String code;

	public NotFoundException(String code, String message) {
		super(message);
		this.code = code;
	}

	public String code() {
		return code;
	}

}
