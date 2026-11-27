package com.planner.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.planner.api.dto.ApiError;
import com.planner.service.SessionNotFoundException;

@RestControllerAdvice
public class ApiExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	@ExceptionHandler(SessionNotFoundException.class)
	ResponseEntity<ApiError> notFound(SessionNotFoundException e) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError("SESSION_NOT_FOUND", "세션을 찾을 수 없습니다."));
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<ApiError> unexpected(Exception e) {
		// 원문 예외는 서버 로그에만 남기고 응답에는 담지 않는다
		log.error("Unhandled error", e);
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
			.body(new ApiError("UNAVAILABLE", "처리를 완료하지 못했습니다. 잠시 후 다시 시도해 주세요."));
	}

}
