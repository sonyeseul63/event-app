package com.planner.tool;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;

import com.planner.domain.Member;
import com.planner.service.MemberService;

/**
 * 회원 정보 조회 Tool (명세서 예시 "회원 정보 조회 Tool", F1203). 내부 데이터(DAO)를 Tool로 연계한다.
 * 세션의 회원만 조회할 수 있고, 이메일 등 불필요한 개인정보는 돌려주지 않는다.
 */
public class MemberTool {

	private final MemberService service;

	private final Long memberId;

	public MemberTool(MemberService service, Long memberId) {
		this.service = service;
		this.memberId = memberId;
	}

	@Tool(description = "현재 사용자의 회원 정보(이름, 집 주소, 저장한 취향)를 조회한다. '집에서 출발' 같은 표현을 해석할 때 쓴다")
	public Map<String, Object> getMemberProfile() {
		if (memberId == null) {
			return Map.of("error", "NOT_A_MEMBER", "message", "회원 정보가 없는 세션입니다. 사용자에게 출발지를 물어보세요.");
		}
		Member m = service.get(memberId);
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("name", m.name());
		out.put("homeAddress", m.homeAddress() == null ? "" : m.homeAddress());
		out.put("preferences", m.preferences() == null ? "" : m.preferences());
		return out;
	}

}
