package com.planner.tool;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.planner.domain.Enums.Category;
import com.planner.domain.Geo;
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

	private static final Logger log = LoggerFactory.getLogger(PlaceTool.class);

	static final int MAX_RESULTS = 5;

	private final PlaceSearchService service;

	private final RunContext ctx;

	private final ResearchState state;

	/** 결과가 이보다 적으면 검색어를 바꿔 보라고 알려 준다 */
	static final int FEW_RESULTS = 3;

	private final Place center;

	private final int maxDistanceM;

	private final Place meetingPlace;

	private final int serpLimit;

	/**
	 * @param center 검색 중심 (첫 조사는 약속 장소, 재조사는 출발지 또는 약속 장소)
	 * @param maxDistanceM 검색 중심에서 이보다 먼 결과는 버린다 (서버 규칙, 좌표 모르면 거르지 않음)
	 * @param meetingPlace 거리 표시 기준 (후보 → 약속 장소)
	 */
	public PlaceTool(PlaceSearchService service, RunContext ctx, ResearchState state, Place center, int maxDistanceM,
			Place meetingPlace, int serpLimit) {
		this.service = service;
		this.ctx = ctx;
		this.state = state;
		this.center = center;
		this.maxDistanceM = maxDistanceM;
		this.meetingPlace = meetingPlace;
		this.serpLimit = serpLimit;
	}

	@Tool(description = "검색 중심(기본: 약속 장소, 재조사 때는 지시된 범위) 주변에서 후보 업체를 찾는다. 업체 소개, 메뉴, 영업 상태, 예약 링크, 리뷰 일부와 근거 ref를 돌려준다")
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
		int tooFar = 0;
		for (PlaceObservation p : r.data()) {
			if (out.size() == MAX_RESULTS) {
				break;
			}
			if (state.excluded(p.name())) {
				continue;
			}
			Integer fromCenter = Geo.meters(center == null ? null : center.lat(), center == null ? null : center.lng(),
					p.lat(), p.lng());
			if (fromCenter != null && fromCenter > maxDistanceM) {
				tooFar++;
				continue;
			}
			state.addPlace(p);
			out.add(describe(p, r.checkedAt()));
		}
		log.info("findPlaces run={} category={} query=\"{}\" kept={} tooFar={}", ctx.runId(), state.category(), query,
				out.size(), tooFar);
		Map<String, Object> result = new LinkedHashMap<>();
		result.put("places", out);
		if (tooFar > 0) {
			result.put("excludedTooFar", tooFar + "곳 (검색 중심에서 " + maxDistanceM + "m 초과)");
		}
		if (out.size() < FEW_RESULTS) {
			result.put("hint", "결과가 적다. 지역명 + 업종 키워드는 남기고, 취향 단어는 빼거나 구체적인 상품·메뉴 이름으로 바꿔 다시 검색한다.");
		}
		return result;
	}

	private Map<String, Object> describe(PlaceObservation p, java.time.Instant at) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("placeId", p.placeId());
		m.put("name", p.name());
		m.put("type", p.type());
		m.put("address", p.address());
		Integer toMeeting = Geo.meters(p.lat(), p.lng(), meetingPlace == null ? null : meetingPlace.lat(),
				meetingPlace == null ? null : meetingPlace.lng());
		String distance = toMeeting == null ? "" : ", 약속 장소에서 직선 약 " + (toMeeting < 1000 ? toMeeting + "m"
				: String.format("%.1fkm", toMeeting / 1000.0));
		if (toMeeting != null) {
			m.put("distanceToMeetingM", toMeeting);
		}
		String placeRef = "place:" + p.placeId();
		ctx.record(new Observation(placeRef, Kind.PLACE, p.placeId(), p.link(),
				"네이버 지도 장소 정보 (" + nz(p.type()) + ", " + nz(p.address()) + distance + ")", null, at));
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
		// 소개·메뉴는 업체가 올린 정보라 '이 상품을 파는가'를 사진 없이 확인하는 근거가 된다.
		// 파싱만 하고 넘기지 않으면 AI는 업종 이름과 리뷰 2~3개로만 판단하게 된다.
		if (p.description() != null) {
			String ref = "intro:" + p.placeId();
			ctx.record(new Observation(ref, Kind.PLACE, p.placeId(), p.link(), "업체 소개: " + cut(p.description(), 80),
					null, at));
			m.put("intro", Map.of("text", cut(p.description(), 120), "ref", ref));
		}
		String menu = menuText(p);
		if (menu != null) {
			String ref = "menu:" + p.placeId();
			ctx.record(new Observation(ref, Kind.PLACE, p.placeId(), p.link(), "메뉴 정보: " + cut(menu, 100), null, at));
			m.put("menu", Map.of("text", cut(menu, 200), "ref", ref));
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

	/** 인기 메뉴(가격 포함)와 인기 메뉴 카드를 한 문장으로 합친다. 둘 다 없으면 null. */
	static String menuText(PlaceObservation p) {
		List<String> parts = new ArrayList<>();
		if (!p.popularMenu().isEmpty()) {
			parts.add("인기 메뉴: " + String.join(", ", p.popularMenu()
				.stream()
				.map(x -> x.price() == null ? x.title() : x.title() + " " + x.price() + "원")
				.toList()));
		}
		parts.addAll(p.infoCards());
		return parts.isEmpty() ? null : String.join(" / ", parts);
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
