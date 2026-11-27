package com.planner.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.planner.domain.Member;
import com.planner.service.MemberService;
import com.planner.service.MemberService.MemberForm;

/** 회원 가입·조회·수정·탈퇴 (인증은 MVP 범위 밖). */
@RestController
@RequestMapping("/api/members")
public class MemberController {

	private final MemberService members;

	public MemberController(MemberService members) {
		this.members = members;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public Member create(@RequestBody MemberForm form) {
		return members.create(form);
	}

	@GetMapping("/{memberId}")
	public Member get(@PathVariable long memberId) {
		return members.get(memberId);
	}

	@PutMapping("/{memberId}")
	public Member update(@PathVariable long memberId, @RequestBody MemberForm form) {
		return members.update(memberId, form);
	}

	@DeleteMapping("/{memberId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@PathVariable long memberId) {
		members.delete(memberId);
	}

}
