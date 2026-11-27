package com.planner.planner;

public class ModelUnavailableException extends RuntimeException {

	public ModelUnavailableException() {
		super("LLM_BASE_URL, GMS_API_KEY, LLM_MODEL 설정이 필요합니다.");
	}

}
