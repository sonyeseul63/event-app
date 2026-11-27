package com.planner.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.planner.dto.ApiError;
import com.planner.planner.ModelUnavailableException;
import com.planner.service.ConflictException;
import com.planner.service.NotFoundException;

/** 오류 본문은 {code, message}. 제공자 원문 오류나 키는 응답에 담지 않는다 (§10). */
@RestControllerAdvice
public class ApiExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

	@ExceptionHandler(NotFoundException.class)
	ResponseEntity<ApiError> notFound(NotFoundException e) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError(e.code(), e.getMessage()));
	}

	@ExceptionHandler(ConflictException.class)
	ResponseEntity<ApiError> conflict(ConflictException e) {
		return ResponseEntity.status(e.status()).body(new ApiError(e.code(), e.getMessage()));
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<ApiError> badBody(HttpMessageNotReadableException e) {
		return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT)
			.body(new ApiError("INVALID_INPUT", "요청 본문을 읽을 수 없습니다."));
	}

	@ExceptionHandler(ModelUnavailableException.class)
	ResponseEntity<ApiError> modelUnavailable(ModelUnavailableException e) {
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new ApiError("CONFIG_REQUIRED", e.getMessage()));
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<ApiError> unexpected(Exception e) {
		// 원문 예외는 서버 로그에만 남기고 응답에는 담지 않는다
		log.error("Unhandled error", e);
		return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
			.body(new ApiError("UNAVAILABLE", "처리를 완료하지 못했습니다. 잠시 후 다시 시도해 주세요."));
	}

}
