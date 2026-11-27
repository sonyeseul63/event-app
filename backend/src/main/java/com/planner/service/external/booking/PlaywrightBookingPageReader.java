package com.planner.service.external.booking;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.TimeoutError;
import com.microsoft.playwright.options.AriaRole;
import com.microsoft.playwright.options.LoadState;
import com.microsoft.playwright.options.WaitForSelectorState;
import com.microsoft.playwright.options.WaitUntilState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.planner.service.external.UrlSanitizer;

/**
 * 네이버 예약 페이지에서 날짜·인원을 실제로 선택한 뒤 활성화된 시간 버튼을 읽는다 (§8.4, Python booking_form.py 이식).
 * 읽기 전용: 예약 신청·결제 버튼은 누르지 않고, 예약 페이지 밖으로의 이동과 GET 외 이동은 막는다.
 * 브라우저는 요청 때마다 띄우고 닫는다 (동시에 1개).
 */
public class PlaywrightBookingPageReader implements BookingPageReader {

	private static final Logger log = LoggerFactory.getLogger(PlaywrightBookingPageReader.class);

	private static final Pattern MONTH = Pattern.compile("^\\d{4}\\.\\s*\\d{1,2}$");

	private static final Pattern PARTY_BUTTON = Pattern.compile("^\\d+명$");

	private static final Pattern PARTY_RANGE = Pattern.compile("^\\d+\\s*[~～-]\\s*\\d+명$");

	private static final Pattern PRICE = Pattern.compile("([\\d,]+)\\s*원");

	private static final Set<String> BADGES = Set.of("선결제", "바로확정", "예약", "예약하기", "대표", "NEW", "BEST");

	/** 페이지가 받아 둔 상품 데이터 (Apollo 캐시의 BizItem) */
	static final String BIZ_ITEMS = """
			() => {
			  let c = {};
			  try { c = window.__APOLLO_CLIENT__.cache.extract(); } catch (e) { c = window.__APOLLO_STATE__ || {}; }
			  return Object.values(c).filter(v => v && v.__typename === 'BizItem' && v.bizItemId && v.name)
			    .map(v => ({ id: String(v.bizItemId), biz: String(v.businessId || ''), name: String(v.name), price: Number(v.price) || 0 }));
			}""";

	/**
	 * 요청한 연월("2026. 12")이 보이는 달력 영역을 찾아, 그 안의 날짜 칸 하나에 표시(data-planner-day)를 붙인다.
	 * 상품 사진 번호 같은 다른 숫자나 넘어가는 중인 이전 달 달력과 섞이지 않게 한다. 찾은 칸 수를 돌려준다.
	 */
	static final String MARK_DAY = """
			([y, m, d]) => {
			  document.querySelectorAll('[data-planner-day]').forEach(e => e.removeAttribute('data-planner-day'));
			  const label = y + '.' + m;
			  const months = [...document.querySelectorAll('*')].filter(e => e.children.length <= 3
			    && (e.innerText || '').replace(/\\s/g, '') === label && e.getBoundingClientRect().width);
			  let cal = months[0];
			  for (let i = 0; i < 8 && cal; i++) { cal = cal.parentElement; if (cal && /일\\s*월\\s*화/.test(cal.innerText || '')) break; }
			  if (!cal) return 0;
			  const want = String(d);
			  const cells = [...cal.querySelectorAll('*')].filter(e => (e.innerText || '').trim() === want
			    && ![...e.children].some(ch => (ch.innerText || '').trim() === want) && e.getBoundingClientRect().width);
			  if (cells.length === 1) cells[0].setAttribute('data-planner-day', '1');
			  return cells.length;
			}""";

	/** 누를 수 있는 시간 버튼. 오전·오후 묶음 제목이 있으면 붙인다 ("오후 1:00"). */
	static final String TIME_BUTTONS = """
			es => es.filter(e => e.getBoundingClientRect().width && e.getBoundingClientRect().height && !e.disabled
			    && e.getAttribute('aria-disabled') !== 'true' && /^\\d{1,2}:\\d{2}$/.test((e.innerText || '').trim()))
			  .map(e => {
			    let p = e.parentElement, half = '';
			    for (let i = 0; i < 4 && p && !half; i++, p = p.parentElement) {
			      const m = (p.innerText || '').trim().match(/^(오전|오후)/);
			      if (m) half = m[1] + ' ';
			    }
			    return half + e.innerText.trim();
			  })""";

	static final String USER_AGENT = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 "
			+ "(KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36";

	private final String channel;

	private final Semaphore oneBrowser = new Semaphore(1);

	/** @param channel 설치된 브라우저 채널 (예: chrome). 비우면 Playwright 내장 Chromium */
	public PlaywrightBookingPageReader(String channel) {
		this.channel = channel == null || channel.isBlank() ? null : channel.strip();
	}

	@Override
	public BookingObservation read(String url, LocalDate date, int partySize, String productName) {
		try {
			if (!oneBrowser.tryAcquire(20, TimeUnit.SECONDS)) {
				return BookingObservation.failure("TIMEOUT", url, "다른 예약 조회가 진행 중이에요. 잠시 후 다시 시도해 주세요.");
			}
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return BookingObservation.failure("TIMEOUT", url, "예약 조회가 중단됐어요.");
		}
		try (Playwright pw = create(); Browser browser = launch(pw)) {
			BrowserContext ctx = browser.newContext(new Browser.NewContextOptions().setLocale("ko-KR")
				.setTimezoneId("Asia/Seoul")
				.setViewportSize(430, 932)
				// headless 표시가 붙은 기본 UA에서는 달력 날짜 선택이 반영되지 않는 사례가 있어 일반 브라우저 UA를 쓴다 (미검증)
				.setUserAgent(USER_AGENT));
			guard(ctx);
			Page page = ctx.newPage();
			page.setDefaultTimeout(8_000);
			page.navigate(url, new Page.NavigateOptions().setTimeout(15_000).setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
			settle(page);
			if (!BookingUrls.navigationAllowed(page.url())) {
				return BookingObservation.failure("ACCESS_RESTRICTED", url, "예약 페이지가 로그인이나 다른 페이지로 이동했어요. 예약 페이지에서 직접 확인해 주세요.");
			}
			String itemUrl = url;
			List<BookingObservation.Product> products = List.of();
			if (!BookingUrls.isNaverItem(url)) {
				products = products(page, url);
				BookingObservation.Product chosen = choose(products, productName);
				if (chosen == null) {
					return new BookingObservation(products.isEmpty() ? "PARSE_CHANGED" : "PRODUCT_SELECTION_REQUIRED", null,
							products, List.of(), null, false, url,
							products.isEmpty() ? "예약 상품 목록을 읽지 못했어요. 예약 페이지에서 확인해 주세요."
									: "예약 상품이 여러 개예요. 원하는 상품을 고르면 그 상품의 시간을 확인할 수 있어요.");
				}
				itemUrl = chosen.link();
				page.navigate(itemUrl, new Page.NavigateOptions().setTimeout(15_000).setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
				settle(page);
			}
			BookingObservation o = readItem(page, itemUrl, date, partySize);
			return new BookingObservation(o.status(), o.productName(), products, o.timeOptions(), o.partySize(),
					o.dateVerified(), o.sourceUrl(), o.message());
		}
		catch (TimeoutError e) {
			return BookingObservation.failure("TIMEOUT", url, "예약 페이지가 제때 열리지 않았어요. 예약 페이지에서 직접 확인해 주세요.");
		}
		catch (PlaywrightException e) {
			log.warn("booking page read failed: {} ({})", UrlSanitizer.withoutQuery(url), e.getClass().getSimpleName());
			return BookingObservation.failure("ACCESS_RESTRICTED", url, "예약 페이지를 열지 못했어요. 예약 페이지에서 직접 확인해 주세요.");
		}
		finally {
			oneBrowser.release();
		}
	}

	private Playwright create() {
		Map<String, String> env = new LinkedHashMap<>(System.getenv());
		if (channel != null) {
			// 설치된 Chrome을 쓰면 Playwright 브라우저를 내려받지 않는다
			env.put("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1");
		}
		return Playwright.create(new Playwright.CreateOptions().setEnv(env));
	}

	private Browser launch(Playwright pw) {
		BrowserType.LaunchOptions options = new BrowserType.LaunchOptions().setHeadless(true);
		if (channel != null) {
			options.setChannel(channel);
		}
		return pw.chromium().launch(options);
	}

	/** 이미지·폰트는 받지 않고, 문서 이동은 네이버 예약 호스트의 GET만 허용한다 */
	private static void guard(BrowserContext ctx) {
		ctx.route("**/*", route -> {
			// 판정 중 예외가 나도 요청이 멈추지 않도록 항상 abort/resume 중 하나로 끝낸다
			boolean block;
			try {
				var r = route.request();
				String type = r.resourceType();
				block = "image".equals(type) || "media".equals(type)
						|| ("document".equals(type) && r.isNavigationRequest()
								&& (!"GET".equals(r.method()) || !BookingUrls.navigationAllowed(r.url())));
			}
			catch (RuntimeException e) {
				block = false;
			}
			if (block) {
				route.abort();
			}
			else {
				route.resume();
			}
		});
	}

	private static void settle(Page page) {
		try {
			// SSR 화면이 먼저 보이고 이벤트 핸들러는 늦게 붙는다. 초기 요청이 끝날 때까지 기다린다.
			page.waitForLoadState(LoadState.NETWORKIDLE, new Page.WaitForLoadStateOptions().setTimeout(6_000));
		}
		catch (TimeoutError ignored) {
			// 계속 요청이 오가는 페이지도 있다
		}
	}

	/**
	 * 업체 예약 페이지의 상품 목록. 상품 카드는 링크가 아니므로 페이지가 받아 둔 상품 데이터(BizItem)를 읽고,
	 * 없으면 /items/ 링크로 대신한다. 같은 업체 상품만 남긴다.
	 */
	@SuppressWarnings("unchecked")
	static List<BookingObservation.Product> products(Page page, String bizUrl) {
		String bizId = BookingUrls.naverBizId(bizUrl);
		Map<String, BookingObservation.Product> out = new LinkedHashMap<>();
		List<Map<String, Object>> items = (List<Map<String, Object>>) page.evaluate(BIZ_ITEMS);
		for (Map<String, Object> it : items == null ? List.<Map<String, Object>>of() : items) {
			if (bizId != null && !bizId.equals(String.valueOf(it.get("biz")))) {
				continue;
			}
			String link = BookingUrls.naverItemUrl(bizUrl, String.valueOf(it.get("id")));
			String name = String.valueOf(it.get("name")).strip();
			long price = it.get("price") instanceof Number n ? n.longValue() : 0;
			if (link != null && !name.isEmpty()) {
				out.putIfAbsent(link, new BookingObservation.Product(name.length() > 200 ? name.substring(0, 200) : name,
						price > 0 ? String.format("%,d원", price) : null, link));
			}
		}
		if (!out.isEmpty()) {
			return List.copyOf(out.values());
		}
		List<Map<String, String>> anchors = (List<Map<String, String>>) page.locator("a[href*='/items/']")
			.evaluateAll("es => es.map(e => ({href: e.href, text: e.innerText || ''}))");
		for (Map<String, String> a : anchors) {
			String href = a.get("href");
			if (BookingUrls.classify(href) != BookingUrls.Provider.NAVER || !BookingUrls.isNaverItem(href)
					|| (bizId != null && !bizId.equals(BookingUrls.naverBizId(href)))) {
				continue;
			}
			String link = BookingUrls.canonical(href);
			String name = title(a.get("text"));
			if (name == null) {
				continue;
			}
			Matcher price = PRICE.matcher(a.get("text"));
			out.putIfAbsent(link, new BookingObservation.Product(name, price.find() ? price.group(1) + "원" : null, link));
		}
		return List.copyOf(out.values());
	}

	/** 카드 문구에서 배지·숫자를 뺀 첫 줄을 상품명으로 쓴다 (Python product_title 이식) */
	static String title(String label) {
		for (String line : (label == null ? "" : label).split("\\R")) {
			String t = line.strip();
			if (t.isEmpty() || BADGES.contains(t) || t.matches("[\\d\\s/,~명원.]+") || PRICE.matcher(t).matches()) {
				continue;
			}
			return t.length() > 200 ? t.substring(0, 200) : t;
		}
		return null;
	}

	static BookingObservation.Product choose(List<BookingObservation.Product> products, String productName) {
		if (products.size() == 1) {
			return products.get(0);
		}
		if (productName != null && !productName.isBlank()) {
			String want = normalize(productName);
			List<BookingObservation.Product> hits = products.stream().filter(p -> normalize(p.name()).equals(want)).toList();
			if (hits.size() == 1) {
				return hits.get(0);
			}
			hits = products.stream().filter(p -> normalize(p.name()).contains(want)).toList();
			if (hits.size() == 1) {
				return hits.get(0);
			}
		}
		return null;
	}

	private static String normalize(String s) {
		return s.replaceAll("[\\s·,()\\[\\]]", "").toLowerCase();
	}

	/** 상품 페이지: [예약하기] → (인원) → 달력 연월 이동 → 날짜 선택 확인 → 활성 시간 버튼 읽기 */
	private BookingObservation readItem(Page page, String url, LocalDate date, int partySize) {
		String stage = "BOOKING_BUTTON";
		String productName = null;
		Integer party = null;
		boolean dateVerified = false;
		try {
			Locator name = page.locator("h2[class*='Summary__name']");
			if (name.count() == 1) {
				productName = name.innerText().strip();
			}
			boolean partyProduct = anyVisible(page.getByText(PARTY_RANGE));
			Locator book = page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("예약하기").setExact(true));
			if (book.count() > 0) {
				book.first().click();
			}

			stage = "BOOKING_FORM";
			if (partyProduct) {
				page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName(PARTY_BUTTON)).first().waitFor();
			}
			// 달력이 먼저 나오는 상품도, 인원을 고른 뒤 나오는 상품도 있다
			page.waitForFunction("""
					() => Array.from(document.querySelectorAll('button,p,span,div,strong')).some(e => {
					  const r = e.getBoundingClientRect(); const t = (e.innerText || '').trim();
					  return r.width && r.height && ((e.tagName === 'BUTTON' && /^\\d+명$/.test(t)) || /^\\d{4}\\.\\s*\\d{1,2}$/.test(t));
					})""", null, new Page.WaitForFunctionOptions().setTimeout(8_000));

			Locator parties = page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName(PARTY_BUTTON));
			if (anyVisible(parties)) {
				stage = "PARTY";
				Locator button = page.getByRole(AriaRole.BUTTON,
						new Page.GetByRoleOptions().setName(partySize + "명").setExact(true));
				if (button.count() == 0) {
					return new BookingObservation("PARSE_CHANGED", productName, List.of(), List.of(), null, false, url,
							partySize + "명을 고를 수 없는 상품이에요. 예약 페이지에서 인원을 확인해 주세요.");
				}
				button.first().click();
				party = partySize;
			}

			stage = "MONTH";
			boolean reached = false;
			for (int i = 0; i < 13 && !reached; i++) {
				Locator month = page.getByText(MONTH);
				month.first().waitFor();
				Set<String> shown = new LinkedHashSet<>();
				for (String v : month.allTextContents()) {
					if (MONTH.matcher(v.strip()).matches()) {
						shown.add(v.strip().replaceAll("\\s", ""));
					}
				}
				if (shown.size() != 1) {
					throw new IllegalStateException("ambiguous month");
				}
				String[] ym = shown.iterator().next().split("\\.");
				int y = Integer.parseInt(ym[0]);
				int m = Integer.parseInt(ym[1]);
				if (y == date.getYear() && m == date.getMonthValue()) {
					reached = true;
					break;
				}
				boolean forward = y < date.getYear() || (y == date.getYear() && m < date.getMonthValue());
				String current = month.first().innerText();
				page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName(forward ? "다음달" : "이전달").setExact(true))
					.click();
				page.getByText(current, new Page.GetByTextOptions().setExact(true))
					.first()
					.waitFor(new Locator.WaitForOptions().setState(WaitForSelectorState.HIDDEN));
			}
			if (!reached) {
				return new BookingObservation("NO_TIMES", productName, List.of(), List.of(), party, false, url,
						"예약 달력에서 " + date + "을(를) 열 수 없어요. 아직 예약을 받지 않는 날짜일 수 있어요.");
			}

			stage = "DAY";
			// 달력(연월 표시가 있는 영역) 안에서만 날짜 칸을 찾는다. 상품 사진 번호 같은 다른 숫자와 섞이지 않게.
			Object found = page.evaluate(MARK_DAY, List.of(date.getYear(), date.getMonthValue(), date.getDayOfMonth()));
			if (!(found instanceof Number n) || n.intValue() != 1) {
				return new BookingObservation("PARSE_CHANGED", productName, List.of(), List.of(), party, false, url,
						"달력에서 날짜를 하나로 확인하지 못했어요. 예약 페이지에서 직접 선택해 주세요.");
			}
			page.locator("[data-planner-day='1']").click();

			stage = "SELECTED_DATE";
			try {
				// 화면에 보이는 글자(innerText)에 "12. 5. (토)"가 나타날 때까지 (숨은 복제 요소는 제외)
				page.waitForFunction("([m, d]) => new RegExp('(^|\\\\D)' + m + '\\\\.\\\\s*' + d + '\\\\.\\\\s*\\\\(').test(document.body.innerText)",
						List.of(date.getMonthValue(), date.getDayOfMonth()), new Page.WaitForFunctionOptions().setTimeout(5_000));
			}
			catch (TimeoutError e) {
				// 날짜 선택을 확인하지 못하면 시간을 내지 않는다. 예약 불가로 단정하지 않는다.
				return new BookingObservation("PARSE_CHANGED", productName, List.of(), List.of(), party, false, url,
						date + " 날짜 선택을 확인하지 못했어요. 예약 불가를 뜻하지 않으니 예약 페이지에서 직접 확인해 주세요.");
			}
			dateVerified = true;

			stage = "TIME_OPTIONS";
			page.waitForFunction(
					"() => Array.from(document.querySelectorAll('button')).some(b => /^\\d{1,2}:\\d{2}$/.test((b.innerText || '').trim()))",
					null, new Page.WaitForFunctionOptions().setTimeout(6_000));
			@SuppressWarnings("unchecked")
			List<String> rows = (List<String>) page.locator("button").evaluateAll(TIME_BUTTONS);
			List<String> times = new ArrayList<>(new LinkedHashSet<>(rows));
			String note = productName != null && productName.matches(".*(이용\\s*예약|홀\\s*예약).*")
					? " 이 상품은 매장 이용 예약이라 케이크·꽃 픽업 시간과 다를 수 있어요." : "";
			return times.isEmpty()
					? new BookingObservation("NO_TIMES", productName, List.of(), List.of(), party, true, url,
							"선택한 날짜에 누를 수 있는 시간 버튼이 없어요. 마감으로 단정하지 말고 예약 페이지에서 확인해 주세요." + note)
					: new BookingObservation("OBSERVED_TIMES", productName, List.of(), times, party, true, url,
							"선택한 날짜·인원에서 누를 수 있던 시간 버튼이에요. 확인 이후 마감될 수 있고, 예약 확정이 아니에요." + note);
		}
		catch (TimeoutError e) {
			if ("TIME_OPTIONS".equals(stage)) {
				return new BookingObservation("NO_TIMES", productName, List.of(), List.of(), party, dateVerified, url,
						"선택한 날짜에 시간 버튼이 나타나지 않았어요. 마감으로 단정하지 말고 예약 페이지에서 확인해 주세요.");
			}
			return failed(stage, productName, url);
		}
		catch (RuntimeException e) {
			return failed(stage, productName, url);
		}
	}

	private static BookingObservation failed(String stage, String productName, String url) {
		log.info("booking page parse stopped at {}: {}", stage, UrlSanitizer.withoutQuery(url));
		String label = switch (stage) {
			case "BOOKING_BUTTON" -> "예약하기 버튼 열기";
			case "BOOKING_FORM" -> "예약 조건 화면 열기";
			case "PARTY" -> "인원 선택";
			case "MONTH" -> "예약 달력의 연월 확인";
			case "DAY" -> "예약 날짜 선택";
			case "SELECTED_DATE" -> "선택한 날짜 확인";
			default -> "예약 페이지 조회";
		};
		return new BookingObservation("PARSE_CHANGED", productName, List.of(), List.of(), null, false, url,
				label + " 단계에서 확인을 마치지 못했어요. 예약 불가를 뜻하지 않으니 예약 페이지에서 확인해 주세요.");
	}

	private static boolean anyVisible(Locator l) {
		int n = l.count();
		for (int i = 0; i < n; i++) {
			if (l.nth(i).isVisible()) {
				return true;
			}
		}
		return false;
	}

}
