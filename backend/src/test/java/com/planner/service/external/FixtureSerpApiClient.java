package com.planner.service.external;

import java.io.InputStream;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import com.planner.config.PlannerProperties;
import com.planner.service.external.naver.NaverMapsParser;
import com.planner.service.external.naver.PlaceObservation;

import tools.jackson.databind.json.JsonMapper;

/** 2026-11-27 실측 응답 fixture를 돌려주는 SerpApi. 실제 호출·쿼터를 쓰지 않는다. */
public class FixtureSerpApiClient extends SerpApiClient {

	public final AtomicInteger naverMapsCalls = new AtomicInteger();

	public FixtureSerpApiClient() {
		super(new PlannerProperties.SerpApi("fixture", 8), null);
	}

	@Override
	public ToolResult<List<PlaceObservation>> naverMaps(String query, String center) {
		naverMapsCalls.incrementAndGet();
		String file = query.contains("케이크") ? "naver_maps_cake.json" : "naver_maps_flower.json";
		try (InputStream in = getClass().getResourceAsStream("/fixtures/serpapi/" + file)) {
			return ToolResult.success("SERPAPI", NaverMapsParser.parse(JsonMapper.builder().build().readTree(in)));
		}
		catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	@Override
	public ToolResult<WebResult> webSearch(String query, String engine) {
		return ToolResult.failure("SERPAPI", "NO_RESULTS", "fixture");
	}

}
