package com.planner.service.external;

import java.util.List;

/**
 * 웹 검색 결과. naver 엔진이면 예약 상품(booking_results)과 블로그 글(inline_images_results)도 담는다.
 * naver 엔진은 웹 문서가 1~2건뿐이고 후기는 블로그 글 목록으로 따로 온다.
 */
public record WebResult(List<Item> items, List<BookingProduct> bookingProducts, List<Post> posts) {

	public WebResult {
		items = List.copyOf(items);
		bookingProducts = List.copyOf(bookingProducts);
		posts = List.copyOf(posts);
	}

	public boolean isEmpty() {
		return items.isEmpty() && bookingProducts.isEmpty() && posts.isEmpty();
	}

	/** 블로그 글. 본문은 오지 않고 제목·작성일만 온다. */
	public record Post(String title, String url, String date) {
	}

	public record Item(String title, String url, String snippet) {
	}

	public record BookingProduct(String title, String price, String url, String availableUntil) {
	}

}
