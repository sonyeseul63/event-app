package com.planner.dao;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 세션·메시지·후보 DAO (MyBatis, resources/mapper/SessionDao.xml). 중첩 구조는 JSON 컬럼에 저장한다. */
@Mapper
public interface SessionDao {

	record SessionRow(String sessionId, Long memberId, String constraintsJson, String itineraryJson,
			int lastDisplayNo, LocalDateTime createdAt, LocalDateTime updatedAt) {
	}

	record MessageRow(String messageId, String sessionId, String role, String text, String candidateIdsJson,
			LocalDateTime createdAt) {
	}

	record CandidateRow(String sessionId, String candidateId, String category, String status, int displayNo,
			String dataJson, String openingJson, long version, LocalDateTime updatedAt) {
	}

	int insertSession(SessionRow row);

	int updateSession(SessionRow row);

	Optional<SessionRow> findSession(String sessionId);

	int insertMessage(MessageRow row);

	List<MessageRow> findMessages(String sessionId);

	int updateCandidate(CandidateRow row);

	int insertCandidate(CandidateRow row);

	List<CandidateRow> findCandidates(String sessionId);

	int countMessages(@Param("sessionId") String sessionId);

}
