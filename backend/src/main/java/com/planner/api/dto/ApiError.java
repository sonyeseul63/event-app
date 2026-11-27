package com.planner.api.dto;

/** 오류 본문. 제공자 원문 오류나 키를 담지 않는다 (§10). */
public record ApiError(String code, String message) {
}
