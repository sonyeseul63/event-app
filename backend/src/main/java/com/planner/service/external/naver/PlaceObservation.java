package com.planner.service.external.naver;

import java.util.List;

/**
 * naver_maps 결과 1건을 정규화한 관측. 사진·리뷰 원문은 요청 처리 중 메모리에서만 쓰고 저장하지 않는다 (§8.3).
 */
public record PlaceObservation(String placeId, String name, String type, String link, String address, Double lat,
		Double lng, String phone, OpeningInfo opening, String bookingLink, String talktalkLink, Integer reviewCount,
		Double rating, List<String> images, List<String> userPhotos, List<String> reviewSnippets,
		List<MenuItem> popularMenu, String description, List<String> infoCards) {

	public PlaceObservation {
		images = List.copyOf(images);
		userPhotos = List.copyOf(userPhotos);
		reviewSnippets = List.copyOf(reviewSnippets);
		popularMenu = List.copyOf(popularMenu);
		infoCards = List.copyOf(infoCards);
	}

	public record MenuItem(String title, Integer price) {
	}

}
