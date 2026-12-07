package com.planner.service.external.naver;

import java.util.ArrayList;
import java.util.List;

import tools.jackson.databind.JsonNode;

/** SerpApi naver_maps 응답(local_results)을 {@link PlaceObservation}으로 바꾼다. 없는 필드는 비워 둔다. */
public final class NaverMapsParser {

	private NaverMapsParser() {
	}

	public static List<PlaceObservation> parse(JsonNode root) {
		List<PlaceObservation> out = new ArrayList<>();
		for (JsonNode r : root.path("local_results")) {
			String id = text(r, "place_id");
			String name = text(r, "title");
			String link = text(r, "link");
			if (id == null || name == null || link == null) {
				continue;
			}
			JsonNode gps = r.path("gps_coordinates");
			Double lat = gps.hasNonNull("latitude") ? gps.path("latitude").asDouble() : null;
			Double lng = gps.hasNonNull("longitude") ? gps.path("longitude").asDouble() : null;
			String address = text(r, "road_address") != null ? join(text(r, "address"), text(r, "road_address"))
					: text(r, "address");
			List<String> images = new ArrayList<>();
			r.path("images").forEach(x -> {
				if (x.isString()) {
					images.add(x.asString());
				}
			});
			List<String> userPhotos = new ArrayList<>();
			r.path("user_photos").forEach(x -> {
				String t = text(x, "thumbnail");
				if (t != null) {
					userPhotos.add(t);
				}
			});
			List<String> snippets = new ArrayList<>();
			r.path("user_reviews").forEach(x -> {
				String s = text(x, "snippet");
				if (s != null) {
					snippets.add(s);
				}
			});
			List<PlaceObservation.MenuItem> menu = new ArrayList<>();
			r.path("popular_menu").forEach(x -> {
				String t = text(x, "title");
				if (t != null) {
					menu.add(new PlaceObservation.MenuItem(t,
							x.hasNonNull("extracted_price") ? x.path("extracted_price").asInt() : null));
				}
			});
			// 인기 메뉴 카드는 popular_menu가 없는 업체에도 붙어서 '이 업체가 그 상품을 파는가'의 근거가 된다
			List<String> infoCards = new ArrayList<>();
			r.path("info_cards").forEach(x -> {
				String d = text(x, "description");
				if (d != null) {
					String t = text(x, "title");
					infoCards.add(t == null ? d : t + ": " + d);
				}
			});
			OpeningInfo opening = HoursParser.parse(text(r, "hours"), text(r, "open_state"), text(r, "day_off"),
					text(r, "day_off_description"));
			out.add(new PlaceObservation(id, name, text(r, "type"), link, address, lat, lng, text(r, "phone"), opening,
					text(r, "booking_link"), text(r, "talktalk_link"),
					r.hasNonNull("reviews") ? r.path("reviews").asInt() : null,
					r.hasNonNull("rating") ? r.path("rating").asDouble() : null, images, userPhotos, snippets, menu,
					text(r, "description"), infoCards));
		}
		return out;
	}

	private static String join(String a, String b) {
		if (a == null) {
			return b;
		}
		return b.startsWith(a) ? b : a + " " + b;
	}

	public static String text(JsonNode node, String field) {
		JsonNode v = node.path(field);
		if (v.isMissingNode() || v.isNull()) {
			return null;
		}
		String s = v.asString();
		return s == null || s.isBlank() ? null : s;
	}

}
