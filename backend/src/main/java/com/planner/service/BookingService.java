package com.planner.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import org.springframework.stereotype.Service;

import com.planner.config.ClockConfig;
import com.planner.domain.Candidate;
import com.planner.domain.ConstraintState;
import com.planner.domain.Session;
import com.planner.dto.BookingCheck;
import com.planner.service.external.booking.BookingObservation;
import com.planner.service.external.booking.BookingPageReader;
import com.planner.service.external.booking.BookingUrls;

/**
 * 예약 가능 시간 조회 (§8.4). LLM 조사 루프에는 노출하지 않고, 선택·결정한 후보에 대해 사용자가 요청할 때만 실행한다.
 * 세션당 분당 3회, 같은 후보·날짜·인원·상품 조합은 10분 캐시. 결과는 조회 시각 기준 관측이며 후보 상태를 바꾸지 않는다.
 */
@Service
public class BookingService {

	static final int PER_MINUTE = 3;

	static final Duration CACHE_TTL = Duration.ofMinutes(10);

	/** 예약 상품에 인원 선택이 있는데 사용자가 인원을 말하지 않았을 때 쓰는 값 */
	static final int DEFAULT_PARTY = 2;

	private final BookingPageReader reader;

	private final Clock clock;

	/** 예약 호스트가 공인 IP로만 풀리는지 (테스트에서는 DNS 조회 없이 대체) */
	private final Predicate<String> publicHost;

	private final Map<String, BookingCheck> cache = new ConcurrentHashMap<>();

	private final Map<String, Deque<Instant>> calls = new ConcurrentHashMap<>();

	@org.springframework.beans.factory.annotation.Autowired
	public BookingService(BookingPageReader reader, Clock clock) {
		this(reader, clock, BookingUrls::resolvesToPublic);
	}

	BookingService(BookingPageReader reader, Clock clock, Predicate<String> publicHost) {
		this.reader = reader;
		this.clock = clock;
		this.publicHost = publicHost;
	}

	/**
	 * @param date yyyy-MM-dd. 비우면 약속 날짜
	 * @param partySize 비우면 2명
	 * @param productName 업체에 상품이 여러 개일 때 고를 상품
	 */
	public BookingCheck check(Session s, String candidateId, String date, Integer partySize, String productName) {
		Candidate c = s.locked(() -> s.candidate(candidateId));
		if (c == null) {
			throw new NotFoundException("CANDIDATE_NOT_FOUND", "후보를 찾을 수 없습니다.");
		}
		if (!c.chosen()) {
			throw new ConflictException("CANDIDATE_NOT_CHOSEN", "선택하거나 결정한 후보만 예약 시간을 확인할 수 있어요.");
		}
		ConstraintState cs = s.locked(s::constraints);
		LocalDate day = resolveDate(date, cs);
		int party = partySize != null && partySize > 0 && partySize <= 20 ? partySize : DEFAULT_PARTY;
		Instant now = clock.instant();

		String link = c.bookingLink();
		BookingUrls.Provider provider = BookingUrls.classify(link);
		if (provider != BookingUrls.Provider.NAVER) {
			String msg = link == null ? "이 후보에는 예약 링크가 없어요. 장소 링크에서 예약 방법을 확인해 주세요."
					: "이 예약처는 자동 조회를 지원하지 않아요. 예약 페이지에서 직접 확인해 주세요.";
			return BookingCheck.of(BookingObservation.failure("PROVIDER_UNSUPPORTED", provider == null ? null : link, msg),
					day, now);
		}

		String key = candidateId + "|" + day + "|" + party + "|" + (productName == null ? "" : productName.strip());
		BookingCheck hit = cache.get(key);
		if (hit != null && Duration.between(hit.checkedAt(), now).compareTo(CACHE_TTL) < 0) {
			return hit.asCached();
		}
		acquire(s.id(), now);
		if (!publicHost.test(link)) {
			return BookingCheck.of(BookingObservation.failure("ACCESS_RESTRICTED", link, "예약 페이지 주소를 확인하지 못했어요."), day,
					now);
		}
		BookingObservation o = reader.read(BookingUrls.canonical(link), day, party, productName);
		BookingCheck result = BookingCheck.of(o, day, clock.instant());
		cache.put(key, result);
		return result;
	}

	private LocalDate resolveDate(String date, ConstraintState cs) {
		LocalDate today = LocalDate.now(clock.withZone(ClockConfig.SEOUL));
		LocalDate day;
		if (date != null && !date.isBlank()) {
			try {
				day = LocalDate.parse(date.strip());
			}
			catch (DateTimeParseException e) {
				throw new ConflictException(422, "INVALID_DATE", "날짜는 2026-12-05 형식으로 알려 주세요.");
			}
		}
		else if (cs.appointmentAt() != null) {
			day = cs.appointmentAt().atZoneSameInstant(ClockConfig.SEOUL).toLocalDate();
		}
		else {
			throw new ConflictException(422, "DATE_REQUIRED", "약속 날짜를 먼저 알려 주시면 그 날짜로 확인할게요.");
		}
		if (day.isBefore(today)) {
			throw new ConflictException(422, "DATE_IN_PAST", "지난 날짜는 확인할 수 없어요.");
		}
		return day;
	}

	/** 세션당 분당 3회 (실제 페이지 조회만 센다) */
	private void acquire(String sessionId, Instant now) {
		Deque<Instant> q = calls.computeIfAbsent(sessionId, k -> new ArrayDeque<>());
		synchronized (q) {
			while (!q.isEmpty() && Duration.between(q.peekFirst(), now).toSeconds() >= 60) {
				q.pollFirst();
			}
			if (q.size() >= PER_MINUTE) {
				throw new ConflictException(429, "RATE_LIMITED", "예약 시간 확인은 1분에 3번까지 할 수 있어요. 잠시 후 다시 시도해 주세요.");
			}
			q.addLast(now);
		}
	}

}
