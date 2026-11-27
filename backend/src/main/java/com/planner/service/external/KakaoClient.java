package com.planner.service.external;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.planner.domain.Enums.TravelMode;
import com.planner.domain.Place;

import tools.jackson.databind.JsonNode;

/**
 * 카카오 키워드 검색(장소 좌표 확인, SerpApi 대체 경로)과 도보·대중교통 경로 (§8, D7).
 * 경로 API 사용법은 기존 Python 구현(get_travel_time)에서 이식했다.
 */
@Component
public class KakaoClient {

	static final String SOURCE_LOCAL = "KAKAO_LOCAL";

	static final String SOURCE_ROUTE = "KAKAO_ROUTE";

	private final String key;

	private final HttpJson http;

	@org.springframework.beans.factory.annotation.Autowired
	public KakaoClient(@Value("${KAKAO_REST_API_KEY:}") String key) {
		this(key, new HttpJson(Duration.ofSeconds(12)));
	}

	KakaoClient(String key, HttpJson http) {
		this.key = key;
		this.http = http;
	}

	public record Route(int minutes, Integer distanceM, String sourceUrl, TravelMode mode) {
	}

	public ToolResult<List<Place>> keyword(String query, String categoryGroupCode) {
		if (key == null || key.isBlank()) {
			return ToolResult.failure(SOURCE_LOCAL, "MISSING_KEY", "Kakao REST key is missing");
		}
		Map<String, String> p = new LinkedHashMap<>();
		p.put("query", query);
		p.put("size", "5");
		if (categoryGroupCode != null) {
			p.put("category_group_code", categoryGroupCode);
		}
		ToolResult<JsonNode> r = http.get(SOURCE_LOCAL, "https://dapi.kakao.com/v2/local/search/keyword.json", p,
				Map.of("Authorization", "KakaoAK " + key));
		if (!r.ok()) {
			return ToolResult.failure(SOURCE_LOCAL, r.error().code(), r.error().message());
		}
		List<Place> places = new ArrayList<>();
		for (JsonNode d : r.data().path("documents")) {
			try {
				String url = d.path("place_url").asString("").replaceFirst("^http://", "https://");
				String addr = d.path("road_address_name").asString("");
				places.add(new Place(d.path("place_name").asString(), url,
						addr.isBlank() ? d.path("address_name").asString(null) : addr,
						Double.parseDouble(d.path("y").asString()), Double.parseDouble(d.path("x").asString())));
			}
			catch (RuntimeException ignored) {
				// 좌표가 없는 행은 건너뛴다
			}
		}
		return places.isEmpty() ? ToolResult.failure(SOURCE_LOCAL, "NO_RESULTS", "No places found")
				: ToolResult.success(SOURCE_LOCAL, places);
	}

	public ToolResult<Route> route(double fromLat, double fromLng, double toLat, double toLng, TravelMode mode) {
		if (key == null || key.isBlank()) {
			return ToolResult.failure(SOURCE_ROUTE, "MISSING_KEY", "Kakao REST key is missing");
		}
		String endpoint = mode == TravelMode.WALK ? "walk" : "publictraffic";
		ToolResult<JsonNode> r = http.get(SOURCE_ROUTE, "https://dapi.kakao.com/v2/routing/" + endpoint,
				Map.of("start_x", String.valueOf(fromLng), "start_y", String.valueOf(fromLat), "end_x",
						String.valueOf(toLng), "end_y", String.valueOf(toLat)),
				Map.of("Authorization", "KakaoAK " + key));
		if (!r.ok()) {
			return ToolResult.failure(SOURCE_ROUTE, r.error().code(), r.error().message());
		}
		return parseRoute(r.data(), mode);
	}

	static ToolResult<Route> parseRoute(JsonNode body, TravelMode mode) {
		List<JsonNode> routes = new ArrayList<>();
		if (mode == TravelMode.WALK) {
			routes.add(body.path("route"));
		}
		else {
			body.path("routes").forEach(routes::add);
		}
		Route best = null;
		for (JsonNode route : routes) {
			JsonNode p = route.path("properties");
			if (!p.path("totalTime").isInt() || p.path("totalTime").asInt() < 0) {
				continue;
			}
			int seconds = p.path("totalTime").asInt();
			Route candidate = new Route((int) Math.ceil(seconds / 60.0),
					p.hasNonNull("totalDistance") ? p.path("totalDistance").asInt() : null,
					p.path("landingUrl").asString(null), mode);
			if (best == null || candidate.minutes() < best.minutes()) {
				best = candidate;
			}
		}
		return best == null ? ToolResult.failure(SOURCE_ROUTE, "ROUTE_NOT_FOUND", "No route duration observed")
				: ToolResult.success(SOURCE_ROUTE, best);
	}

}
