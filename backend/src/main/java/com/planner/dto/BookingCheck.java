package com.planner.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.planner.service.external.booking.BookingObservation;

/**
 * POST /candidates/{cid}/booking-check 응답 (§8.4). 화면은 "{checkedAt}에 확인한 {requestedDate}의 예약 가능 시간"으로 보여준다.
 * 예약 확정이 아니며, 후보 상태나 run에는 영향을 주지 않는다.
 */
public record BookingCheck(String status, LocalDate requestedDate, Integer partySize, String productName,
		List<BookingObservation.Product> products, List<String> timeOptions, boolean dateVerified, Instant checkedAt,
		String sourceUrl, String message, boolean cached) {

	public static BookingCheck of(BookingObservation o, LocalDate date, Instant checkedAt) {
		// 날짜 선택을 확인하지 못했으면 시간 목록을 내지 않는다 (date_verified 규칙)
		List<String> times = o.dateVerified() ? o.timeOptions() : List.of();
		return new BookingCheck(o.status(), date, o.partySize(), o.productName(), o.products(), times, o.dateVerified(),
				checkedAt, o.sourceUrl(), o.message(), false);
	}

	public BookingCheck asCached() {
		return new BookingCheck(status, requestedDate, partySize, productName, products, timeOptions, dateVerified,
				checkedAt, sourceUrl, message, true);
	}

}
