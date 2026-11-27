package com.planner.service.external.naver;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.List;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 2026-11-27 실측 응답 fixture로 파서를 검증한다 (§9.2 P0 실측). */
class NaverMapsParserTest {

	static JsonNode fixture(String name) throws Exception {
		try (InputStream in = NaverMapsParserTest.class.getResourceAsStream("/fixtures/serpapi/" + name)) {
			return JsonMapper.builder().build().readTree(in);
		}
	}

	@Test
	void flowerFixture() throws Exception {
		List<PlaceObservation> places = NaverMapsParser.parse(fixture("naver_maps_flower.json"));
		assertThat(places).hasSize(70);
		PlaceObservation first = places.get(0);
		assertThat(first.placeId()).isEqualTo("2077195995");
		assertThat(first.link()).startsWith("https://map.naver.com/");
		assertThat(first.lat()).isNotNull();
		assertThat(first.bookingLink()).startsWith("https://m.booking.naver.com/");
		assertThat(first.images()).isNotEmpty();
		assertThat(first.reviewSnippets()).isNotEmpty();
		assertThat(first.opening().close()).isNotNull();
		assertThat(places.stream().filter(p -> !p.userPhotos().isEmpty()).count()).isEqualTo(55);
	}

	@Test
	void cakeFixtureHasNoReviewSnippets() throws Exception {
		List<PlaceObservation> places = NaverMapsParser.parse(fixture("naver_maps_cake.json"));
		assertThat(places).hasSize(25);
		assertThat(places).allMatch(p -> p.reviewSnippets().isEmpty());
		assertThat(places).allMatch(p -> !p.images().isEmpty());
	}

	@Test
	void allObservedHoursPatternsAreRecognized() throws Exception {
		for (String f : List.of("naver_maps_flower.json", "naver_maps_cake.json")) {
			for (PlaceObservation p : NaverMapsParser.parse(fixture(f))) {
				if (!p.opening().raw().isBlank()) {
					assertThat(p.opening().recognized()).as(p.name() + ": " + p.opening().raw()).isTrue();
				}
			}
		}
	}

}
