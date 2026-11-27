package com.planner.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.planner.dao.MemberDao;
import com.planner.domain.Member;
import com.planner.domain.Place;
import com.planner.service.external.KakaoClient;

/** 회원 관리. 주소를 저장할 때 좌표도 함께 확인해 두면 출발지 기본값으로 바로 쓸 수 있다. */
@Service
public class MemberService {

	private final MemberDao dao;

	private final KakaoClient kakao;

	public MemberService(MemberDao dao, KakaoClient kakao) {
		this.dao = dao;
		this.kakao = kakao;
	}

	public record MemberForm(String email, String name, String homeAddress, String preferences) {
	}

	@Transactional
	public Member create(MemberForm form) {
		if (form.email() == null || form.email().isBlank() || form.name() == null || form.name().isBlank()) {
			throw new ConflictException(422, "INVALID_INPUT", "이메일과 이름은 필수입니다.");
		}
		if (dao.findByEmail(form.email()).isPresent()) {
			throw new ConflictException("EMAIL_EXISTS", "이미 가입된 이메일입니다.");
		}
		MemberDao.MemberInsert row = new MemberDao.MemberInsert();
		row.email = form.email().strip();
		row.name = form.name().strip();
		row.homeAddress = form.homeAddress();
		row.preferences = form.preferences();
		Place home = geocode(form.homeAddress());
		if (home != null) {
			row.homeLat = home.lat();
			row.homeLng = home.lng();
		}
		dao.insert(row);
		return get(row.memberId);
	}

	public Member get(long memberId) {
		return dao.findById(memberId).orElseThrow(() -> new NotFoundException("MEMBER_NOT_FOUND", "회원을 찾을 수 없습니다."));
	}

	@Transactional
	public Member update(long memberId, MemberForm form) {
		Member current = get(memberId);
		String address = form.homeAddress() != null ? form.homeAddress() : current.homeAddress();
		Double lat = current.homeLat();
		Double lng = current.homeLng();
		if (form.homeAddress() != null && !form.homeAddress().equals(current.homeAddress())) {
			Place home = geocode(form.homeAddress());
			lat = home == null ? null : home.lat();
			lng = home == null ? null : home.lng();
		}
		dao.update(new Member(memberId, current.email(), form.name() != null ? form.name() : current.name(), address, lat,
				lng, form.preferences() != null ? form.preferences() : current.preferences(), current.createdAt()));
		return get(memberId);
	}

	@Transactional
	public void delete(long memberId) {
		if (dao.delete(memberId) == 0) {
			throw new NotFoundException("MEMBER_NOT_FOUND", "회원을 찾을 수 없습니다.");
		}
	}

	private Place geocode(String address) {
		if (address == null || address.isBlank()) {
			return null;
		}
		var r = kakao.keyword(address, null);
		return r.ok() ? r.data().get(0) : null;
	}

}
