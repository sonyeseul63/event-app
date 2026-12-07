package com.planner.service.external;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.stereotype.Component;

import com.planner.config.PlannerProperties;
import com.planner.service.external.naver.NaverMapsParser;
import com.planner.service.external.naver.PlaceObservation;

import tools.jackson.databind.JsonNode;

/**
 * SerpApi 어댑터 (§9). naver_maps = 찾기+상세, google/naver = 웹 검색. 월간 호출 수를 메모리에서 센다 (§9.3).
 */
@Component
public class SerpApiClient {

	static final String BASE = "https://serpapi.com/search.json";

	static final String SOURCE = "SERPAPI";

	private final PlannerProperties.SerpApi props;

	private final HttpJson http;

	private final AtomicInteger callsThisProcess = new AtomicInteger();

	@org.springframework.beans.factory.annotation.Autowired
	public SerpApiClient(PlannerProperties properties) {
		this(properties.serpapi(), new HttpJson(Duration.ofSeconds(20)));
	}

	SerpApiClient(PlannerProperties.SerpApi props, HttpJson http) {
		this.props = props;
		this.http = http;
	}

	public int callsThisProcess() {
		return callsThisProcess.get();
	}

	/** @param center 검색 중심 "위도,경도". null이면 SerpApi 기본값(서울시청). */
	public ToolResult<List<PlaceObservation>> naverMaps(String query, String center) {
		Map<String, String> p = new LinkedHashMap<>();
		p.put("engine", "naver_maps");
		p.put("query", query);
		if (center != null) {
			p.put("center", center);
		}
		ToolResult<JsonNode> r = call(p);
		if (!r.ok()) {
			return ToolResult.failure(SOURCE, r.error().code(), r.error().message());
		}
		List<PlaceObservation> places = NaverMapsParser.parse(r.data());
		return places.isEmpty() ? ToolResult.failure(SOURCE, "NO_RESULTS", "No places found")
				: ToolResult.success(SOURCE, places);
	}

	/** @param engine "google" 또는 "naver" */
	public ToolResult<WebResult> webSearch(String query, String engine) {
		Map<String, String> p = new LinkedHashMap<>();
		if ("naver".equals(engine)) {
			p.put("engine", "naver");
			p.put("query", query);
		}
		else {
			p.put("engine", "google");
			p.put("q", query);
			p.put("hl", "ko");
			p.put("gl", "kr");
		}
		ToolResult<JsonNode> r = call(p);
		if (!r.ok()) {
			return ToolResult.failure(SOURCE, r.error().code(), r.error().message());
		}
		WebResult web = parseWeb(r.data());
		return web.isEmpty()
				? ToolResult.failure(SOURCE, "NO_RESULTS", "No web results") : ToolResult.success(SOURCE, web);
	}

	static WebResult parseWeb(JsonNode root) {
		List<WebResult.Item> items = new ArrayList<>();
		for (String key : List.of("organic_results", "web_results")) {
			for (JsonNode n : root.path(key)) {
				String url = NaverMapsParser.text(n, "link");
				if (url != null && items.size() < 5) {
					items.add(new WebResult.Item(NaverMapsParser.text(n, "title"), url,
							NaverMapsParser.text(n, "snippet")));
				}
			}
		}
		List<WebResult.BookingProduct> products = new ArrayList<>();
		for (JsonNode n : root.path("booking_results").path("items")) {
			String url = NaverMapsParser.text(n, "link");
			if (url != null) {
				products.add(new WebResult.BookingProduct(NaverMapsParser.text(n, "title"),
						NaverMapsParser.text(n, "price"), url, NaverMapsParser.text(n, "available_until")));
			}
		}
		List<WebResult.Post> posts = new ArrayList<>();
		for (JsonNode n : root.path("inline_images_results")) {
			String url = NaverMapsParser.text(n, "link");
			String title = NaverMapsParser.text(n, "title");
			if (url != null && title != null && posts.size() < 5) {
				posts.add(new WebResult.Post(title, url, NaverMapsParser.text(n, "date")));
			}
		}
		return new WebResult(items, products, posts);
	}

	private ToolResult<JsonNode> call(Map<String, String> params) {
		if (props == null || !props.configured()) {
			return ToolResult.failure(SOURCE, "MISSING_KEY", "SerpApi key is missing");
		}
		callsThisProcess.incrementAndGet();
		Map<String, String> p = new LinkedHashMap<>(params);
		p.put("api_key", props.apiKey());
		ToolResult<JsonNode> r = http.get(SOURCE, BASE, p, Map.of());
		if (r.ok() && r.data().hasNonNull("error")) {
			String msg = r.data().path("error").asString("");
			// "no results" 류는 정상 응답의 빈 결과로 본다
			return msg.toLowerCase().contains("hasn't returned any results")
					? ToolResult.failure(SOURCE, "NO_RESULTS", "No results")
					: ToolResult.failure(SOURCE, "API_ERROR", "SerpApi returned an error");
		}
		return r;
	}

}
