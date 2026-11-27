package com.planner.domain;

import java.time.Instant;
import java.util.List;

import com.planner.domain.Enums.MessageRole;

/** 대화 메시지. 추천 카드는 복사본이 아니라 candidateIds로 후보를 참조한다 (§4.1). */
public record ConversationMessage(String id, MessageRole role, String text, List<String> candidateIds,
		Instant createdAt) {

	public ConversationMessage {
		candidateIds = List.copyOf(candidateIds);
	}

}
