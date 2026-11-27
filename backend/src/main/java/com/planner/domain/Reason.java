package com.planner.domain;

import com.planner.domain.Enums.Basis;

/**
 * 추천 이유. observationRef는 근거가 된 관측(사진 판단 항목, 리뷰, 경로 등)을 가리킨다 (§7.4 2-1).
 */
public record Reason(String claim, Basis basis, Evidence evidence, String observationRef) {
}
