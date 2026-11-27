package com.planner.tool;

import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.planner.domain.Enums.TravelMode;
import com.planner.domain.Place;
import com.planner.planner.ResearchState;
import com.planner.planner.RunContext;
import com.planner.planner.RunContext.Kind;
import com.planner.planner.RunContext.Observation;
import com.planner.service.RouteService;
import com.planner.service.external.KakaoClient;
import com.planner.service.external.ToolResult;
import com.planner.service.external.naver.PlaceObservation;

/** 이동시간 Tool. findPlaces 결과의 좌표를 입력으로 쓴다 (연쇄 호출, F1204). 결과는 추정치(ESTIMATED). */
public class RouteTool {

	private final RouteService service;

	private final RunContext ctx;

	private final ResearchState state;

	private final Place meeting;

	private final TravelMode mode;

	public RouteTool(RouteService service, RunContext ctx, ResearchState state, Place meeting, TravelMode mode) {
		this.service = service;
		this.ctx = ctx;
		this.state = state;
		this.meeting = meeting;
		this.mode = mode == null ? TravelMode.TRANSIT : mode;
	}

	@Tool(description = "후보 업체에서 약속 장소까지 이동시간(분)을 추정한다")
	public Map<String, Object> travelTime(@ToolParam(description = "findPlaces 결과의 placeId") String placeId) {
		PlaceObservation p = state.place(placeId);
		if (p == null) {
			return Map.of("error", "UNKNOWN_PLACE");
		}
		ctx.progress(state.category(), "이동시간 계산 중");
		ToolResult<KakaoClient.Route> r = service.route(new Place(p.name(), p.link(), p.address(), p.lat(), p.lng()),
				meeting, mode);
		if (!r.ok()) {
			return Map.of("error", r.error().code());
		}
		String ref = "route:" + placeId;
		String label = r.data().mode() == TravelMode.WALK ? "도보" : "대중교통";
		ctx.record(new Observation(ref, Kind.ROUTE, placeId, r.data().sourceUrl() != null ? r.data().sourceUrl() : p.link(),
				"약속 장소까지 " + label + " 약 " + r.data().minutes() + "분 (카카오 경로 추정)", null, r.checkedAt()));
		return Map.of("placeId", placeId, "minutes", r.data().minutes(), "mode", label, "ref", ref);
	}

}
