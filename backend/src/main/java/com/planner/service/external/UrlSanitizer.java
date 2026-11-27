package com.planner.service.external;

import java.net.URI;

/** 로그·trace에 남길 URL에서 query string을 제거한다 (SerpApi api_key 등, §8.1). */
public final class UrlSanitizer {

	private UrlSanitizer() {
	}

	public static String withoutQuery(String url) {
		if (url == null) {
			return null;
		}
		try {
			URI u = URI.create(url);
			return u.getScheme() + "://" + u.getHost() + (u.getPath() == null ? "" : u.getPath());
		}
		catch (IllegalArgumentException e) {
			int q = url.indexOf('?');
			return q < 0 ? url : url.substring(0, q);
		}
	}

}
