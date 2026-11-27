package com.planner.service.external;

import java.util.List;

/** 웹 검색 결과. naver 엔진이면 예약 상품(booking_results)도 담는다. */
public record WebResult(List<Item> items, List<BookingProduct> bookingProducts) {

	public WebResult {
		items = List.copyOf(items);
		bookingProducts = List.copyOf(bookingProducts);
	}

	public record Item(String title, String url, String snippet) {
	}

	public record BookingProduct(String title, String price, String url, String availableUntil) {
	}

}
