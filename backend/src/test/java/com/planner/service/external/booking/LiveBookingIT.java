package com.planner.service.external.booking;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import tools.jackson.databind.json.JsonMapper;

/**
 * 네이버 예약 페이지 실조회 (V7). PLANNER_LIVE=true 일 때만 실행하고, 외부 호출을 줄이기 위해 상품 페이지 1곳만 연다.
 * 읽기만 하고 예약 신청은 하지 않는다. 결과는 target/live-booking.json.
 * 대상 변경: BOOKING_URL (업체 URL이면 상품 목록까지만 읽는다), 날짜: BOOKING_DATE (기본 7일 뒤)
 */
@EnabledIfEnvironmentVariable(named = "PLANNER_LIVE", matches = "true")
class LiveBookingIT {

	@Test
	void readsOneBookingPage() throws Exception {
		String url = System.getenv().getOrDefault("BOOKING_URL",
				"https://m.booking.naver.com/booking/6/bizes/753159/items/5573181");
		String date = System.getenv("BOOKING_DATE");
		LocalDate day = date != null ? LocalDate.parse(date) : LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(7);
		var reader = new PlaywrightBookingPageReader(System.getenv().getOrDefault("PLAYWRIGHT_CHANNEL", "chrome"));

		long t0 = System.currentTimeMillis();
		BookingObservation o = reader.read(url, day, 2, null);
		long ms = System.currentTimeMillis() - t0;

		Files.writeString(Path.of("target/live-booking.json"), JsonMapper.builder()
			.build()
			.writerWithDefaultPrettyPrinter()
			.writeValueAsString(Map.of("url", url, "date", day.toString(), "ms", ms, "result", o)), StandardCharsets.UTF_8);
		assertThat(o.status()).isNotBlank();
	}

}
