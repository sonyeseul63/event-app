package com.planner.dao;

import java.util.Optional;

import org.apache.ibatis.annotations.Mapper;

import com.planner.domain.Member;

/** 회원 DAO (MyBatis, resources/mapper/MemberDao.xml). */
@Mapper
public interface MemberDao {

	int insert(MemberInsert member);

	Optional<Member> findById(long memberId);

	Optional<Member> findByEmail(String email);

	int update(Member member);

	int delete(long memberId);

	/** insert 후 생성 키를 돌려받기 위한 가변 파라미터. */
	class MemberInsert {

		public Long memberId;

		public String email;

		public String name;

		public String homeAddress;

		public Double homeLat;

		public Double homeLng;

		public String preferences;

	}

}
