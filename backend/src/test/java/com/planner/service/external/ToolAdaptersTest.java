package com.planner.service.external;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import com.planner.domain.Enums.TravelMode;

import tools.jackson.databind.json.JsonMapper;

class ToolAdaptersTest {

	static final JsonMapper JSON = JsonMapper.builder().build();

	@Test
	void urlSanitizerDropsQuery() {
		assertThat(UrlSanitizer.withoutQuery("https://serpapi.com/search.json?engine=naver_maps&api_key=SECRET"))
			.isEqualTo("https://serpapi.com/search.json");
	}

	@Test
	void kakaoRoutePicksShortestTransit() {
		var body = JSON.readTree("""
				{"routes":[{"properties":{"totalTime":1800,"totalDistance":9000,"landingUrl":"https://map.kakao.com/a"}},
				           {"properties":{"totalTime":1479,"totalDistance":8000,"landingUrl":"https://map.kakao.com/b"}}]}""");
		var r = KakaoClient.parseRoute(body, TravelMode.TRANSIT);
		assertThat(r.ok()).isTrue();
		assertThat(r.data().minutes()).isEqualTo(25);
		assertThat(r.data().sourceUrl()).isEqualTo("https://map.kakao.com/b");
	}

	@Test
	void kakaoRouteMissingDurationFails() {
		var r = KakaoClient.parseRoute(JSON.readTree("{\"route\":{}}"), TravelMode.WALK);
		assertThat(r.ok()).isFalse();
		assertThat(r.error().code()).isEqualTo("ROUTE_NOT_FOUND");
	}

	@Test
	void webParseReadsOrganicAndBooking() {
		var web = SerpApiClient.parseWeb(JSON.readTree("""
				{"organic_results":[{"title":"t","link":"https://a.com/x","snippet":"s"}],
				 "booking_results":{"items":[{"title":"레터링 케이크","price":"45,000원","link":"https://m.booking.naver.com/booking/1"}]}}"""));
		assertThat(web.items()).hasSize(1);
		assertThat(web.bookingProducts()).extracting(WebResult.BookingProduct::price).containsExactly("45,000원");
	}

	@Test
	void serpApiWithoutKeyFailsFast() {
		var client = new SerpApiClient(new com.planner.config.PlannerProperties.SerpApi("", 8), null);
		var r = client.naverMaps("성수동 꽃집", null);
		assertThat(r.ok()).isFalse();
		assertThat(r.error().code()).isEqualTo("MISSING_KEY");
	}

	@Test
	void imageHostAllowlistAndMagicBytes() {
		assertThat(ImageFetcher.allowedHost("ldb-phinf.pstatic.net")).isTrue();
		assertThat(ImageFetcher.allowedHost("evil.com")).isFalse();
		assertThat(ImageFetcher.allowedHost("pstatic.net.evil.com")).isFalse();
		assertThat(ImageFetcher.mime(new byte[] { (byte) 0xff, (byte) 0xd8, (byte) 0xff, 0 })).isEqualTo("image/jpeg");
		assertThat(ImageFetcher.mime("<html>".getBytes())).isNull();
	}

}
