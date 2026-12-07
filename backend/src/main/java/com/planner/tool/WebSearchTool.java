package com.planner.tool;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.planner.planner.ResearchState;
import com.planner.planner.RunContext;
import com.planner.planner.RunContext.Kind;
import com.planner.planner.RunContext.Observation;
import com.planner.service.WebSearchService;
import com.planner.service.external.ToolResult;
import com.planner.service.external.WebResult;

/** 웹 검색 Tool (후기·리드타임·예약 상품·인스타그램). 결과 문장은 신뢰하지 않는 데이터다. */
public class WebSearchTool {

	private final WebSearchService service;

	private final RunContext ctx;

	private final ResearchState state;

	private final int serpLimit;

	private int seq;

	public WebSearchTool(WebSearchService service, RunContext ctx, ResearchState state, int serpLimit) {
		this.service = service;
		this.ctx = ctx;
		this.state = state;
		this.serpLimit = serpLimit;
	}

	@Tool(description = "웹에서 업체 후기, 주문제작 리드타임, 예약 상품·가격, 인스타그램을 찾는다")
	public Map<String, Object> searchWeb(@ToolParam(description = "검색어 (예: ○○케이크 주문제작 며칠 전)") String query,
			@ToolParam(description = "google 또는 naver(예약 상품이 필요할 때)", required = false) String engine,
			@ToolParam(description = "특정 업체에 대한 검색이면 그 placeId", required = false) String placeId) {
		if (ctx.incrementSerpCalls() > serpLimit) {
			return Map.of("error", "QUOTA_EXCEEDED");
		}
		String bound = placeId != null && state.place(placeId) != null ? placeId : null;
		ctx.progress(state.category(), "웹에서 추가 정보 확인 중");
		ToolResult<WebResult> r = service.search(query, engine);
		if (!r.ok()) {
			return Map.of("error", r.error().code());
		}
		List<Map<String, String>> items = new ArrayList<>();
		for (WebResult.Item it : r.data().items()) {
			String ref = "web:" + (++seq);
			ctx.record(new Observation(ref, Kind.WEB, bound, it.url(),
					"웹 검색: " + PlaceTool.nz(it.title()) + " — " + PlaceTool.cut(PlaceTool.nz(it.snippet()), 100), null,
					r.checkedAt()));
			items.add(Map.of("title", PlaceTool.nz(it.title()), "snippet", PlaceTool.cut(PlaceTool.nz(it.snippet()), 200),
					"ref", ref));
		}
		List<Map<String, String>> products = new ArrayList<>();
		for (WebResult.BookingProduct b : r.data().bookingProducts()) {
			String ref = "web:" + (++seq);
			ctx.record(new Observation(ref, Kind.BOOKING, bound, b.url(),
					"예약 상품: " + PlaceTool.nz(b.title()) + " " + PlaceTool.nz(b.price()), null, r.checkedAt()));
			products.add(Map.of("title", PlaceTool.nz(b.title()), "price", PlaceTool.nz(b.price()), "ref", ref));
		}
		// 블로그 글은 제목만 온다. 제목에 드러난 사실(웨이팅, 판매 단위 등)만 추정 근거로 쓴다.
		List<Map<String, String>> posts = new ArrayList<>();
		for (WebResult.Post b : r.data().posts()) {
			String ref = "web:" + (++seq);
			ctx.record(new Observation(ref, Kind.WEB, bound, b.url(),
					"블로그 글 제목: " + PlaceTool.cut(b.title(), 100) + (b.date() == null ? "" : " (" + b.date() + ")"),
					null, r.checkedAt()));
			posts.add(Map.of("title", PlaceTool.cut(b.title(), 120), "date", PlaceTool.nz(b.date()), "ref", ref));
		}
		return Map.of("results", items, "bookingProducts", products, "blogPosts", posts);
	}

}
