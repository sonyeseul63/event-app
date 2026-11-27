package com.planner.service.external.booking;

import java.time.LocalDate;

/** 예약 페이지 읽기. 운영은 Playwright 구현, 테스트는 가짜 구현을 쓴다. */
public interface BookingPageReader {

	/**
	 * @param url 허용 호스트로 판정된 네이버 예약 URL (업체 또는 상품)
	 * @param date 조회할 날짜
	 * @param partySize 인원 선택이 필요한 상품에서 고를 인원
	 * @param productName 업체에 상품이 여러 개일 때 고를 상품 이름 (없으면 상품이 1개일 때만 진행)
	 */
	BookingObservation read(String url, LocalDate date, int partySize, String productName);

}
