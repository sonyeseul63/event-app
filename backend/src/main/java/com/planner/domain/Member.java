package com.planner.domain;

import java.time.LocalDateTime;

/** 회원. homeAddress는 출발지 기본값, preferences는 기본 취향으로 쓴다 (MemberTool). */
public record Member(Long memberId, String email, String name, String homeAddress, Double homeLat, Double homeLng,
		String preferences, LocalDateTime createdAt) {
}
