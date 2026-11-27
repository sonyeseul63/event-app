package com.planner.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.planner.domain.Candidate;
import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.CandidateStatus;
import com.planner.domain.Enums.Category;
import com.planner.domain.Place;
import com.planner.domain.Session;
import com.planner.dto.BookingCheck;
import com.planner.service.external.booking.BookingObservation;
import com.planner.service.external.booking.BookingPageReader;
import com.planner.service.external.booking.BookingUrls;

/** 예약 가능 시간 조회 규칙 (§8.4). 브라우저·네트워크 없이 가짜 리더로 검증한다. */
class BookingServiceTest {

	static final String NAVER = "https://m.booking.naver.com/booking/6/bizes/753159";

	final Clock clock = Clock.fixed(Instant.parse("2026-11-28T03:00:00Z"), ZoneId.of("Asia/Seoul"));

	final List<String> reads = new ArrayList<>();

	final BookingPageReader fake = (url, date, party, product) -> {
		reads.add(url + "|" + date + "|" + party);
		return new BookingObservation("OBSERVED_TIMES", "케이크", List.of(), List.of("오후 1:00", "오후 2:00"), null, true, url,
				"관측");
	};

	final BookingService service = new BookingService(fake, clock, url -> true);

	Session session(CandidateStatus status, String link) {
		Session s = new Session("s1", clock.instant());
		s.constraints(new ConstraintState(1, null, OffsetDateTime.parse("2026-12-05T18:00:00+09:00"), null, null, null,
				List.of(Category.CAKE), Map.of(), Map.of(), Map.of()));
		s.putCandidate(new Candidate("CAKE-1", Category.CAKE, 1, new Place("케이크집", null, null, null, null), link,
				List.of(), List.of(), null, status, null, 1, 1, null));
		return s;
	}

	@Test
	void usesAppointmentDateAndDefaultPartyForChosenCandidate() {
		BookingCheck r = service.check(session(CandidateStatus.SELECTED, NAVER), "CAKE-1", null, null, null);
		assertThat(r.status()).isEqualTo("OBSERVED_TIMES");
		assertThat(r.requestedDate()).isEqualTo(LocalDate.parse("2026-12-05"));
		assertThat(r.timeOptions()).containsExactly("오후 1:00", "오후 2:00");
		assertThat(reads).containsExactly(NAVER + "|2026-12-05|2");
	}

	@Test
	void rejectsCandidateThatIsNotChosen() {
		assertThatThrownBy(() -> service.check(session(CandidateStatus.SUGGESTED, NAVER), "CAKE-1", null, null, null))
			.isInstanceOfSatisfying(ConflictException.class, e -> assertThat(e.status()).isEqualTo(409));
		assertThat(reads).isEmpty();
	}

	@Test
	void unsupportedProviderIsNotCrawled() {
		BookingCheck r = service.check(session(CandidateStatus.CONFIRMED, "https://app.catchtable.co.kr/ct/shop/abc"),
				"CAKE-1", null, null, null);
		assertThat(r.status()).isEqualTo("PROVIDER_UNSUPPORTED");
		assertThat(reads).isEmpty();
	}

	@Test
	void cachesSameRequestAndLimitsPerMinute() {
		Session s = session(CandidateStatus.SELECTED, NAVER);
		service.check(s, "CAKE-1", "2026-12-05", 2, null);
		assertThat(service.check(s, "CAKE-1", "2026-12-05", 2, null).cached()).isTrue();
		service.check(s, "CAKE-1", "2026-12-06", 2, null);
		service.check(s, "CAKE-1", "2026-12-07", 2, null);
		assertThat(reads).hasSize(3);
		assertThatThrownBy(() -> service.check(s, "CAKE-1", "2026-12-08", 2, null))
			.isInstanceOfSatisfying(ConflictException.class, e -> assertThat(e.status()).isEqualTo(429));
	}

	@Test
	void pastDateIsRejected() {
		assertThatThrownBy(() -> service.check(session(CandidateStatus.SELECTED, NAVER), "CAKE-1", "2026-11-01", null, null))
			.isInstanceOfSatisfying(ConflictException.class, e -> assertThat(e.status()).isEqualTo(422));
	}

	@Test
	void timesAreDroppedWhenDateWasNotVerified() {
		BookingService unverified = new BookingService((url, date, party, product) -> new BookingObservation("OBSERVED_TIMES",
				null, List.of(), List.of("12:00"), null, false, url, "x"), clock, url -> true);
		assertThat(unverified.check(session(CandidateStatus.SELECTED, NAVER), "CAKE-1", null, null, null).timeOptions())
			.isEmpty();
	}

	@Test
	void bookingUrlRules() {
		assertThat(BookingUrls.classify(NAVER)).isEqualTo(BookingUrls.Provider.NAVER);
		assertThat(BookingUrls.classify("http://m.booking.naver.com/booking/6/bizes/1")).isNull();
		assertThat(BookingUrls.classify("https://evil.example.com/booking/6/bizes/1")).isNull();
		assertThat(BookingUrls.classify("https://user@m.booking.naver.com/booking/6/bizes/1")).isNull();
		assertThat(BookingUrls.naverItemUrl(NAVER, "5573181"))
			.isEqualTo("https://m.booking.naver.com/booking/6/bizes/753159/items/5573181");
		assertThat(BookingUrls.isNaverItem(NAVER + "/items/1")).isTrue();
		assertThat(BookingUrls.navigationAllowed("https://nid.naver.com/login")).isFalse();
	}

}
