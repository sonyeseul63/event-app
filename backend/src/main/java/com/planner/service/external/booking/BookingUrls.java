package com.planner.service.external.booking;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 예약 링크 판정과 SSRF 방어 (§8.4, Python reservation_channels.py 이식).
 * 허용 호스트의 https GET만 연다. 사용자 정보·포트가 붙은 URL, 사설·루프백 IP로 풀리는 호스트는 거부한다.
 */
public final class BookingUrls {

	public enum Provider {
		NAVER, CATCHTABLE, TABLING
	}

	static final Set<String> NAVER_HOSTS = Set.of("booking.naver.com", "m.booking.naver.com");

	private static final Pattern NAVER_PATH = Pattern.compile("/booking/(\\d+)/bizes/(\\d+)(?:/items/(\\d+))?/?");

	private BookingUrls() {
	}

	/** 허용된 예약 제공처면 그 종류, 아니면 null */
	public static Provider classify(String url) {
		URI u = parse(url);
		if (u == null || !"https".equals(u.getScheme()) || u.getUserInfo() != null
				|| (u.getPort() != -1 && u.getPort() != 443) || u.getHost() == null) {
			return null;
		}
		String host = u.getHost().toLowerCase();
		String path = u.getPath() == null ? "" : u.getPath();
		if (NAVER_HOSTS.contains(host) && NAVER_PATH.matcher(path).matches()) {
			return Provider.NAVER;
		}
		if ("app.catchtable.co.kr".equals(host) && path.matches("/ct/shop/[\\w-]+/?")) {
			return Provider.CATCHTABLE;
		}
		if (("www.tabling.co.kr".equals(host) || "tabling.co.kr".equals(host)) && path.matches("/restaurant/[\\w-]+/?")) {
			return Provider.TABLING;
		}
		return null;
	}

	/** 네이버 예약 URL의 업체 번호 (상품 목록에서 같은 업체 상품만 고르기 위해) */
	public static String naverBizId(String url) {
		Matcher m = naverMatcher(url);
		return m == null ? null : m.group(2);
	}

	/** 같은 예약 유형·업체의 상품 URL */
	public static String naverItemUrl(String url, String itemId) {
		Matcher m = naverMatcher(url);
		if (m == null || itemId == null || !itemId.matches("\\d+")) {
			return null;
		}
		return "https://m.booking.naver.com/booking/" + m.group(1) + "/bizes/" + m.group(2) + "/items/" + itemId;
	}

	public static boolean isNaverItem(String url) {
		Matcher m = naverMatcher(url);
		return m != null && m.group(3) != null;
	}

	/** query·fragment를 뗀 정규 URL */
	public static String canonical(String url) {
		URI u = parse(url);
		return u == null ? url : "https://" + u.getHost().toLowerCase() + u.getPath();
	}

	/** 브라우저가 이동해도 되는 주소인지 (예약 페이지 안에서만 이동) */
	public static boolean navigationAllowed(String url) {
		URI u = parse(url);
		return u != null && "https".equals(u.getScheme()) && u.getHost() != null
				&& NAVER_HOSTS.contains(u.getHost().toLowerCase());
	}

	/** 호스트가 공인 IP로만 풀리는지 확인한다 (사설망·루프백 접근 차단) */
	public static boolean resolvesToPublic(String url) {
		URI u = parse(url);
		if (u == null || u.getHost() == null) {
			return false;
		}
		try {
			for (InetAddress a : InetAddress.getAllByName(u.getHost())) {
				if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress()
						|| a.isMulticastAddress()) {
					return false;
				}
			}
			return true;
		}
		catch (UnknownHostException e) {
			return false;
		}
	}

	private static Matcher naverMatcher(String url) {
		if (classify(url) != Provider.NAVER) {
			return null;
		}
		Matcher m = NAVER_PATH.matcher(parse(url).getPath());
		return m.matches() ? m : null;
	}

	private static URI parse(String url) {
		if (url == null) {
			return null;
		}
		try {
			return URI.create(url.strip());
		}
		catch (IllegalArgumentException e) {
			return null;
		}
	}

}
