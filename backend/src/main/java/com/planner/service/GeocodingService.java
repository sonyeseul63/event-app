package com.planner.service;

import java.util.Optional;

import org.springframework.stereotype.Service;

import com.planner.domain.Place;
import com.planner.service.external.KakaoClient;
import com.planner.service.external.ToolResult;

/** "강남역", "신촌" 같은 장소 이름을 좌표로 바꾼다 (출발지·약속 장소). */
@Service
public class GeocodingService {

	private final KakaoClient kakao;

	public GeocodingService(KakaoClient kakao) {
		this.kakao = kakao;
	}

	public Optional<Place> geocode(String text) {
		if (text == null || text.isBlank()) {
			return Optional.empty();
		}
		ToolResult<java.util.List<Place>> r = kakao.keyword(text.strip(), null);
		if (!r.ok()) {
			return Optional.empty();
		}
		Place p = r.data().get(0);
		// 사용자가 말한 이름을 유지하고 좌표만 채운다
		return Optional.of(new Place(text.strip(), p.link(), p.address(), p.lat(), p.lng()));
	}

}
