package com.planner.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 좌표·주소 계산 (결정론적, 외부 호출 없음). */
public final class Geo {

	private static final Pattern GU = Pattern.compile("(\\S+[구군])(?=\\s|$)");

	private static final Pattern DONG = Pattern.compile("(\\S+(?:동|읍|면|가))(?=\\s|$)");

	private Geo() {
	}

	/** 두 장소의 직선거리(m). 좌표를 모르면 null */
	public static Integer meters(Place a, Place b) {
		if (a == null || b == null || !a.hasLocation() || !b.hasLocation()) {
			return null;
		}
		return meters(a.lat(), a.lng(), b.lat(), b.lng());
	}

	public static Integer meters(Double lat1, Double lng1, Double lat2, Double lng2) {
		if (lat1 == null || lng1 == null || lat2 == null || lng2 == null) {
			return null;
		}
		double r = 6_371_000;
		double dLat = Math.toRadians(lat2 - lat1);
		double dLng = Math.toRadians(lng2 - lng1);
		double h = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(lat1))
				* Math.cos(Math.toRadians(lat2)) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
		return (int) Math.round(2 * r * Math.asin(Math.sqrt(h)));
	}

	/**
	 * 주소에서 검색 지역 이름(구·동)을 뽑는다. 예: "서울 강남구 역삼동 858" → [강남구, 역삼동].
	 * 범위를 넓혀 재조사할 때 LLM이 지역을 짐작하지 않도록 서버가 준다.
	 */
	public static List<String> areaNames(String address) {
		List<String> out = new ArrayList<>();
		if (address == null || address.isBlank()) {
			return out;
		}
		Matcher gu = GU.matcher(address);
		if (gu.find()) {
			out.add(gu.group(1));
		}
		Matcher dong = DONG.matcher(address);
		while (dong.find()) {
			String d = dong.group(1);
			if (!out.contains(d) && !d.matches("\\d.*")) {
				out.add(d);
				break;
			}
		}
		return out;
	}

}
