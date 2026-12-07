package com.planner.service;

import java.util.List;

import org.springframework.stereotype.Service;

import com.planner.domain.Place;
import com.planner.service.external.KakaoClient;
import com.planner.service.external.SerpApiClient;
import com.planner.service.external.ToolResult;
import com.planner.service.external.naver.HoursParser;
import com.planner.service.external.naver.PlaceObservation;

/**
 * 장소 찾기 + 상세 (D6). SerpApi naver_maps 1회로 영업 상태·사진·리뷰·예약 링크까지 받는다.
 * SerpApi가 실패하거나 키가 없으면 카카오 키워드 검색으로 대체한다 (상세 정보 없음).
 */
@Service
public class PlaceSearchService {

	private final SerpApiClient serpApi;

	private final KakaoClient kakao;

	public PlaceSearchService(SerpApiClient serpApi, KakaoClient kakao) {
		this.serpApi = serpApi;
		this.kakao = kakao;
	}

	public ToolResult<List<PlaceObservation>> search(String query, Place center, String kakaoCategory) {
		String c = center != null && center.hasLocation() ? center.lat() + "," + center.lng() : null;
		ToolResult<List<PlaceObservation>> primary = serpApi.naverMaps(query, c);
		if (primary.ok() || "NO_RESULTS".equals(primary.error().code())) {
			return primary;
		}
		ToolResult<List<Place>> fallback = kakao.keyword(query, kakaoCategory);
		if (!fallback.ok()) {
			return primary;
		}
		List<PlaceObservation> places = fallback.data()
			.stream()
			.map(p -> new PlaceObservation("kakao-" + Integer.toHexString(p.link().hashCode()), p.name(), null, p.link(),
					p.address(), p.lat(), p.lng(), null, HoursParser.parse(null, null, null, null), null, null, null,
					null, List.of(), List.of(), List.of(), List.of(), null, List.of()))
			.toList();
		return ToolResult.success("KAKAO_LOCAL", places);
	}

}
