package com.planner.planner;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

import com.planner.config.ClockConfig;
import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.Category;
import com.planner.domain.Enums.TravelMode;
import com.planner.domain.Place;
import com.planner.tool.IntentTool.Op;

/**
 * LLM이 해석한 연산을 서버 규칙으로 적용한다 (§7.2). 결정론적이며 LLM을 부르지 않는다.
 * 어떤 카테고리를 다시 조사할지, 일정만 다시 계산할지도 여기서 정한다.
 */
public final class ConstraintApplier {

	static final Pattern REPLACE_INTENT = Pattern.compile("바꿔|바꾸|변경|교체|다른\\s*(곳|데|가게|집)|replace|change",
			Pattern.CASE_INSENSITIVE);

	static final Set<String> CANDIDATE_OPS = Set.of("SELECT_CANDIDATE", "UNSELECT", "CONFIRM_CANDIDATE", "UPDATE_TIME",
			"MARK_FAILED", "REPLACE_CONFIRMED", "CHECK_BOOKING");

	private ConstraintApplier() {
	}

	/**
	 * @param research 다시 조사할 카테고리
	 * @param scheduleChanged 일정만 다시 계산하면 되는 변경(시각·출발지·이동수단)
	 * @param candidateOps 후보 연산 (SelectionService가 처리)
	 * @param issues 적용하지 못한 이유 (사용자에게 안내)
	 */
	public record Applied(ConstraintState state, boolean changed, Set<Category> research, boolean scheduleChanged,
			List<Op> candidateOps, List<String> issues) {
	}

	public static Applied apply(ConstraintState s, List<Op> ops, String userMessage,
			Function<String, Optional<Place>> geocoder) {
		String purpose = s.purpose();
		OffsetDateTime appointment = s.appointmentAt();
		Place origin = s.origin();
		Place meeting = s.meetingPlace();
		TravelMode mode = s.travelMode();
		Set<Category> categories = new LinkedHashSet<>(s.categories());
		Map<String, List<String>> prefs = mutable(s.preferences());
		Map<String, List<String>> hard = mutable(s.hardConstraints());
		Map<Category, List<String>> excluded = new HashMap<>();
		s.excludedPlaces().forEach((k, v) -> excluded.put(k, new ArrayList<>(v)));

		Set<Category> research = EnumSet.noneOf(Category.class);
		boolean changed = false;
		boolean schedule = false;
		boolean researchAll = false;
		List<Op> candidateOps = new ArrayList<>();
		List<String> issues = new ArrayList<>();

		for (Op op : ops == null ? List.<Op>of() : ops) {
			String kind = op.op() == null ? "" : op.op().toUpperCase();
			if (CANDIDATE_OPS.contains(kind)) {
				if ("REPLACE_CONFIRMED".equals(kind) && !replaceAuthorized(op.quote(), userMessage)) {
					issues.add("결정한 업체를 바꾸려면 '다른 곳으로 바꿔줘'처럼 교체 의사를 말해 주세요.");
					continue;
				}
				candidateOps.add(op);
				continue;
			}
			if ("ASK".equals(kind)) {
				continue;
			}
			String field = op.field() == null ? "" : op.field();
			Category cat = category(op.category());
			String value = op.value() == null ? null : op.value().strip();
			boolean add = "ADD".equals(kind);
			switch (kind + ":" + field) {
				case "SET:purpose" -> {
					purpose = value;
					changed = true;
				}
				case "SET:appointmentAt" -> {
					OffsetDateTime parsed = parseDateTime(value);
					if (parsed == null) {
						issues.add("약속 시각을 이해하지 못했어요. 예: 12월 5일 저녁 6시");
					}
					else {
						appointment = parsed;
						changed = schedule = true;
					}
				}
				case "SET:origin" -> {
					origin = geocoder.apply(value).orElse(value == null ? null : new Place(value, null, null, null, null));
					if (origin != null && !origin.hasLocation()) {
						issues.add("출발지 '" + value + "'의 위치를 찾지 못해 이동시간을 계산할 수 없어요.");
					}
					changed = schedule = true;
				}
				case "SET:meetingPlace" -> {
					meeting = geocoder.apply(value).orElse(value == null ? null : new Place(value, null, null, null, null));
					if (meeting != null && !meeting.hasLocation()) {
						issues.add("약속 장소 '" + value + "'의 위치를 찾지 못했어요. 지역 이름으로 검색할게요.");
					}
					changed = schedule = researchAll = true;
				}
				case "SET:travelMode" -> {
					TravelMode m = "WALK".equalsIgnoreCase(value) ? TravelMode.WALK
							: "TRANSIT".equalsIgnoreCase(value) ? TravelMode.TRANSIT : null;
					if (m != null) {
						mode = m;
						changed = schedule = true;
					}
				}
				case "ADD:category", "REMOVE:category" -> {
					Category c = cat != null ? cat : category(value);
					if (c == null) {
						issues.add("준비할 항목은 꽃다발, 케이크, 식당 중에서 골라 주세요.");
					}
					else if (add ? categories.add(c) : categories.remove(c)) {
						changed = true;
						if (add) {
							research.add(c);
						}
					}
				}
				case "ADD:preference", "REMOVE:preference" -> {
					if (edit(prefs, key(cat), value, add)) {
						changed = true;
						touch(cat, categories, research);
						researchAll |= cat == null;
					}
				}
				case "ADD:hardConstraint", "REMOVE:hardConstraint" -> {
					if (edit(hard, key(cat), value, add)) {
						changed = true;
						touch(cat, categories, research);
						researchAll |= cat == null;
					}
				}
				case "ADD:excludedPlace", "REMOVE:excludedPlace" -> {
					if (cat == null || value == null) {
						issues.add("제외할 업체의 종류(꽃다발/케이크/식당)를 알려 주세요.");
					}
					else {
						List<String> list = excluded.computeIfAbsent(cat, k -> new ArrayList<>());
						if (add ? !list.contains(value) && list.add(value) : list.remove(value)) {
							changed = true;
							research.add(cat);
						}
					}
				}
				default -> {
					// 모르는 연산은 무시한다 (LLM 출력을 그대로 신뢰하지 않음)
				}
			}
		}
		if (researchAll) {
			research.addAll(categories);
		}
		research.retainAll(categories);
		ConstraintState next = !changed ? s
				: new ConstraintState(s.version() + 1, purpose, appointment, origin, meeting, mode, List.copyOf(categories),
						freeze(prefs), freeze(hard), freezeCat(excluded));
		return new Applied(next, changed, research, schedule, candidateOps, issues);
	}

	static boolean replaceAuthorized(String quote, String message) {
		return quote != null && !quote.isBlank() && message != null && message.contains(quote.strip())
				&& REPLACE_INTENT.matcher(quote).find();
	}

	static OffsetDateTime parseDateTime(String value) {
		if (value == null) {
			return null;
		}
		try {
			String v = value.strip();
			if (v.length() > 16 && (v.endsWith("Z") || v.matches(".*[+-]\\d{2}:\\d{2}$"))) {
				return OffsetDateTime.parse(v).atZoneSameInstant(ClockConfig.SEOUL).toOffsetDateTime();
			}
			return LocalDateTime.parse(v.length() == 16 ? v : v.substring(0, Math.min(v.length(), 19)))
				.atZone(ClockConfig.SEOUL)
				.toOffsetDateTime();
		}
		catch (DateTimeParseException | StringIndexOutOfBoundsException e) {
			return null;
		}
	}

	public static Category category(String s) {
		if (s == null) {
			return null;
		}
		return switch (s.strip().toUpperCase()) {
			case "FLOWER", "꽃", "꽃다발", "꽃집" -> Category.FLOWER;
			case "CAKE", "케이크" -> Category.CAKE;
			case "RESTAURANT", "식당", "레스토랑" -> Category.RESTAURANT;
			default -> null;
		};
	}

	private static void touch(Category cat, Set<Category> categories, Set<Category> research) {
		if (cat != null) {
			categories.add(cat);
			research.add(cat);
		}
	}

	private static boolean edit(Map<String, List<String>> map, String key, String value, boolean add) {
		if (value == null || value.isBlank()) {
			return false;
		}
		List<String> list = map.computeIfAbsent(key, k -> new ArrayList<>());
		return add ? !list.contains(value) && list.add(value) : list.remove(value);
	}

	private static String key(Category c) {
		return c == null ? ConstraintState.COMMON : c.name();
	}

	private static Map<String, List<String>> mutable(Map<String, List<String>> m) {
		Map<String, List<String>> out = new HashMap<>();
		m.forEach((k, v) -> out.put(k, new ArrayList<>(v)));
		return out;
	}

	private static Map<String, List<String>> freeze(Map<String, List<String>> m) {
		Map<String, List<String>> out = new HashMap<>();
		m.forEach((k, v) -> {
			if (!v.isEmpty()) {
				out.put(k, List.copyOf(v));
			}
		});
		return out;
	}

	private static Map<Category, List<String>> freezeCat(Map<Category, List<String>> m) {
		Map<Category, List<String>> out = new HashMap<>();
		m.forEach((k, v) -> {
			if (!v.isEmpty()) {
				out.put(k, List.copyOf(v));
			}
		});
		return out;
	}

}
