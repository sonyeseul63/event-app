package com.planner.domain;

import java.time.Instant;

/** 이유의 증거. sourceUrl은 같은 run의 Tool 결과에 실제로 있던 URL이어야 한다 (§7.4). */
public record Evidence(String sourceUrl, Instant checkedAt, String summary) {
}
