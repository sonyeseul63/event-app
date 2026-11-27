package com.planner.service;

import org.springframework.stereotype.Service;

import com.planner.service.external.SerpApiClient;
import com.planner.service.external.ToolResult;
import com.planner.service.external.WebResult;

/** 웹 검색 (후기, 주문제작 리드타임, 인스타그램, 예약 상품). google / naver 엔진. */
@Service
public class WebSearchService {

	private final SerpApiClient serpApi;

	public WebSearchService(SerpApiClient serpApi) {
		this.serpApi = serpApi;
	}

	public ToolResult<WebResult> search(String query, String engine) {
		return serpApi.webSearch(query, "naver".equalsIgnoreCase(engine) ? "naver" : "google");
	}

}
