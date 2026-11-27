package com.planner.service.external.booking;

import java.util.List;

/**
 * 예약 페이지에서 관측한 결과 (§8.4). 조회 시각 기준 관측일 뿐 예약 확정이 아니다.
 *
 * @param status OBSERVED_TIMES | NO_TIMES | PRODUCT_SELECTION_REQUIRED | PROVIDER_UNSUPPORTED | ACCESS_RESTRICTED |
 * PARSE_CHANGED | TIMEOUT
 * @param partySize 실제로 선택한 인원 (인원 선택이 없는 상품이면 null)
 * @param dateVerified 요청한 날짜가 페이지에서 선택된 것을 확인했는지. false면 시간 목록을 내지 않는다
 */
public record BookingObservation(String status, String productName, List<Product> products, List<String> timeOptions,
		Integer partySize, boolean dateVerified, String sourceUrl, String message) {

	public BookingObservation {
		products = products == null ? List.of() : List.copyOf(products);
		timeOptions = timeOptions == null ? List.of() : List.copyOf(timeOptions);
	}

	public record Product(String name, String price, String link) {
	}

	public static BookingObservation failure(String status, String sourceUrl, String message) {
		return new BookingObservation(status, null, List.of(), List.of(), null, false, sourceUrl, message);
	}

}
