package com.planner.planner;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.Optional;

import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.Category;
import com.planner.domain.Place;

/**
 * 카테고리 조사 1회의 검색 범위 (F1206 재계획). 첫 조사는 약속 장소 주변에서 하고, 검증을 통과한 후보가 0곳이면
 * 서버가 정한 전략으로 카테고리당 1번만 다시 조사한다. LLM은 전략을 고르지 않고, 주어진 범위 안에서 검색어만 바꾼다.
 *
 * @param center 검색 중심 (findPlaces의 center)
 * @param instruction 조사 프롬프트에 넣을 재조사 지시. 첫 조사는 빈 문자열
 * @param note 재조사로 찾은 후보에 붙일 확인 메모
 */
public record ResearchAttempt(Strategy strategy, Place center, String instruction, String note) {

	public enum Strategy {
		/** 약속 장소 주변, 사용자 조건 그대로 */
		INITIAL,
		/** 케이크·꽃다발: 출발지 주변 (오는 길에 픽업) + 검색어 완화 */
		ORIGIN,
		/** 약속 장소가 속한 구·인근 역으로 범위 확대 + 검색어 완화 */
		WIDER_AREA
	}

	/**
	 * 카테고리별 검색 키워드. 첫 번째가 첫 조사의 기본 키워드이고, 재조사 때는 아직 안 쓴 키워드를 권한다.
	 * 실제로 다른 후보가 나오는 키워드만 둔다 (SerpApi naver_maps 비교, docs/evidence/keyword-compare-20261128.json).
	 * - 꽃: 꽃집·꽃다발·꽃은 결과가 같고 리뷰는 '꽃집'에만 붙는다. '플라워샵'은 미용실·카페가 섞인다 → 꽃집만.
	 * - 케이크: '케이크'는 카페 위주지만 리뷰·방문자 사진이 붙고, '주문제작케이크'는 전문점 위주지만 리뷰가 없다.
	 * - 식당: '맛집'='식당'(곱창·주점 위주), '레스토랑'·'다이닝'은 양식·파인다이닝 위주라 기념일에 맞다.
	 */
	static final Map<Category, List<String>> KEYWORDS = Map.of(
			Category.FLOWER, List.of("꽃집"),
			Category.CAKE, List.of("케이크", "주문제작케이크", "베이커리"),
			Category.RESTAURANT, List.of("레스토랑", "다이닝", "맛집"));

	/** 출발지가 약속 장소에서 이 거리보다 가까우면 같은 동네로 보고 출발지 전략을 쓰지 않는다. */
	static final double SAME_AREA_METERS = 1_500;

	public static ResearchAttempt initial(ConstraintState c) {
		return new ResearchAttempt(Strategy.INITIAL, c.meetingPlace(), "", null);
	}

	/**
	 * 재조사 범위. 케이크·꽃다발이고 출발지가 약속 장소와 떨어져 있으면 출발지 주변, 그 밖에는 범위 확대.
	 *
	 * @param previousQueries 첫 조사에서 쓴 검색어 (같은 검색어를 반복하지 않게)
	 */
	public static Optional<ResearchAttempt> retry(Category category, ConstraintState c, List<String> previousQueries) {
		Place meeting = c.meetingPlace();
		if (meeting == null) {
			return Optional.empty();
		}
		String used = previousQueries.isEmpty() ? "(없음)" : String.join(", ", previousQueries);
		List<String> all = KEYWORDS.get(category);
		String keywordLine = all.size() == 1
				? "업종 키워드는 '" + all.get(0) + "'를 그대로 쓴다 (다른 표현은 같은 결과가 나온다)"
				: "업종 키워드를 아직 안 쓴 것으로 바꿔 본다: " + String.join(", ", unusedKeywords(category, previousQueries));
		Place origin = c.origin();
		boolean pickup = category == Category.CAKE || category == Category.FLOWER;
		if (pickup && origin != null && origin.hasLocation() && farApart(origin, meeting)) {
			return Optional.of(new ResearchAttempt(Strategy.ORIGIN, origin, """
					재조사: 약속 장소(%s) 주변에서는 근거를 갖춘 후보를 찾지 못했다. 이번에는 출발지(%s) 주변에서 오는 길에 픽업할 곳을 찾는다.
					- 검색어는 '%s + 기본 키워드'로 시작하고, 취향 단어는 가장 중요한 1개만 쓰거나 뺀다.
					- 이전 검색어와 다른 검색어를 쓴다. 이전 검색어: %s
					- %s
					- 증거 규칙은 그대로 지킨다.""".formatted(meeting.name(), origin.name(), origin.name(), used, keywordLine),
					"약속 장소 주변에서 찾지 못해 출발지(" + origin.name() + ") 주변에서 찾은 후보"));
		}
		return Optional.of(new ResearchAttempt(Strategy.WIDER_AREA, meeting, """
				재조사: 약속 장소(%s) 바로 주변에서는 근거를 갖춘 후보를 찾지 못했다. 이번에는 범위를 넓혀 찾는다.
				- 약속 장소가 속한 구·동 이름이나 인근 역 이름으로 검색한다 (예: 강남역 → 강남구, 역삼역, 신논현역).
				- 취향 단어는 가장 중요한 1개만 쓰거나 빼고, 이전 검색어와 다른 검색어를 쓴다. 이전 검색어: %s
				- %s
				- 증거 규칙은 그대로 지킨다.""".formatted(meeting.name(), used, keywordLine),
				"약속 장소 바로 주변에서 찾지 못해 범위를 넓혀 찾은 후보 — 이동시간을 확인해 주세요"));
	}

	/** 이전 검색어에 단어로 들어가지 않은 키워드 (예: "강남역 꽃집"을 썼으면 꽃다발·플라워샵·꽃). 모두 썼으면 전체 */
	static List<String> unusedKeywords(Category category, List<String> previousQueries) {
		Set<String> words = previousQueries.stream()
			.flatMap(q -> Arrays.stream(q.split("\\s+")))
			.map(String::strip)
			.collect(Collectors.toSet());
		List<String> all = KEYWORDS.get(category);
		List<String> unused = all.stream().filter(k -> !words.contains(k)).toList();
		return unused.isEmpty() ? all : unused;
	}

	public boolean isRetry() {
		return strategy != Strategy.INITIAL;
	}

	/** 사용자에게 보여줄 재조사 진행 문구 */
	public String progressLabel(String categoryLabel) {
		return switch (strategy) {
			case ORIGIN -> "출발지(" + center.name() + ") 주변에서 " + categoryLabel + " 다시 찾는 중";
			case WIDER_AREA -> categoryLabel + " 범위를 넓혀 다시 찾는 중";
			case INITIAL -> categoryLabel + " 후보 찾는 중";
		};
	}

	static boolean farApart(Place a, Place b) {
		if (!a.hasLocation() || !b.hasLocation()) {
			return true;
		}
		double r = 6_371_000;
		double dLat = Math.toRadians(b.lat() - a.lat());
		double dLng = Math.toRadians(b.lng() - a.lng());
		double h = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(a.lat()))
				* Math.cos(Math.toRadians(b.lat())) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
		return 2 * r * Math.asin(Math.sqrt(h)) > SAME_AREA_METERS;
	}

}
