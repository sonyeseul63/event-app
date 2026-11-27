package com.planner.tool;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.planner.domain.Enums.Category;
import com.planner.domain.Place;
import com.planner.planner.ResearchState;
import com.planner.planner.RunContext;
import com.planner.planner.RunContext.Kind;
import com.planner.planner.RunContext.Observation;
import com.planner.service.PlaceSearchService;
import com.planner.service.external.ToolResult;
import com.planner.service.external.naver.PlaceObservation;

/** 장소 검색 Tool. 로직은 PlaceSearchService에 위임하고, 결과를 Resource로 등록한 뒤 ref와 함께 돌려준다. */
public class PlaceTool {

	static final int MAX_RESULTS = 5;

	private final PlaceSearchService service;

	private final RunContext ctx;

	private final ResearchState state;

	private final Place center;

	private final int serpLimit;

	public PlaceTool(PlaceSearchService service, RunContext ctx, ResearchState state, Place center, int serpLimit) {
		this.service = service;
		this.ctx = ctx;
		this.state = state;
		this.center = center;
		this.serpLimit = serpLimit;
	}

	@Tool(description = "검색 중심(기본: 약속 장소, 재조사 때는 지시된 범위) 주변에서 후보 업체를 찾는다. 영업 상태, 예약 링크, 리뷰 일부와 근거 ref를 돌려준다")
	public Map<String, Object> findPlaces(@ToolParam(description = "짧은 검색어 (예: 강남역 레터링케이크)") String query) {
		if (ctx.incrementSerpCalls() > serpLimit) {
			return Map.of("error", "QUOTA_EXCEEDED", "message", "이번 실행의 외부 검색 한도에 도달했습니다. 지금까지 찾은 후보로 제출하세요.");
		}
		state.addQuery(query);
		ctx.progress(state.category(), label(state.category()) + " 후보 찾는 중");
		ToolResult<List<PlaceObservation>> r = service.search(query, center,
				state.category() == Category.RESTAURANT ? "FD6" : null);
		if (!r.ok()) {
			return Map.of("error", r.error().code());
		}
		List<Map<String, Object>> out = new ArrayList<>();
		for (PlaceObservation p : r.data()) {
			if (out.size() == MAX_RESULTS) {
				break;
			}
			if (state.excluded(p.name())) {
				continue;
			}
			state.addPlace(p);
			out.add(describe(p, r.checkedAt()));
		}
		return Map.of("places", out);
	}

	private Map<String, Object> describe(PlaceObservation p, java.time.Instant at) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("placeId", p.placeId());
		m.put("name", p.name());
		m.put("type", p.type());
		m.put("address", p.address());
		String placeRef = "place:" + p.placeId();
		ctx.record(new Observation(placeRef, Kind.PLACE, p.placeId(), p.link(),
				"네이버 지도 장소 정보 (" + nz(p.type()) + ", " + nz(p.address()) + ")", null, at));
		m.put("ref", placeRef);
		if (p.rating() != null || p.reviewCount() != null) {
			m.put("rating", p.rating());
			m.put("reviewCount", p.reviewCount());
		}
		if (p.opening().recognized()) {
			String ref = "hours:" + p.placeId();
			ctx.record(new Observation(ref, Kind.HOURS, p.placeId(), p.link(), "영업 정보(조회 시점 기준): " + p.opening().raw(),
					null, at));
			m.put("hours", Map.of("text", p.opening().raw(), "ref", ref));
		}
		if (p.bookingLink() != null) {
			String ref = "booking:" + p.placeId();
			ctx.record(new Observation(ref, Kind.BOOKING, p.placeId(), p.bookingLink(), "네이버 예약 페이지가 있음", null, at));
			m.put("booking", Map.of("available", "예약 페이지 있음(예약 가능 여부는 미확인)", "ref", ref));
		}
		List<Map<String, String>> reviews = new ArrayList<>();
		for (int i = 0; i < p.reviewSnippets().size(); i++) {
			String ref = "review:" + p.placeId() + ":" + i;
			String snippet = p.reviewSnippets().get(i);
			ctx.record(new Observation(ref, Kind.REVIEW, p.placeId(), p.link(), "방문자 리뷰: " + cut(snippet, 80), null, at));
			reviews.add(Map.of("text", cut(snippet, 120), "ref", ref));
		}
		if (!reviews.isEmpty()) {
			m.put("reviews", reviews);
		}
		m.put("photoCount", p.userPhotos().size() + p.images().size());
		return m;
	}

	static String label(Category c) {
		return switch (c) {
			case FLOWER -> "꽃집";
			case CAKE -> "케이크";
			case RESTAURANT -> "식당";
		};
	}

	static String cut(String s, int n) {
		return s.length() <= n ? s : s.substring(0, n) + "…";
	}

	static String nz(String s) {
		return s == null ? "" : s;
	}

}
