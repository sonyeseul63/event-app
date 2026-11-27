package com.planner.planner;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.Category;
import com.planner.domain.Geo;
import com.planner.domain.Place;

/**
 * 카테고리 조사 1회의 검색 범위 (F1206 재계획). 첫 조사는 약속 장소 주변에서 하고, 검증을 통과한 후보가 0곳이면
 * 서버가 정한 전략으로 카테고리당 1번만 다시 조사한다. LLM은 전략·지역을 고르지 않고, 주어진 범위 안에서 검색어만 바꾼다.
 *
 * @param center 검색 중심 (findPlaces의 center)
 * @param maxDistanceM 검색 중심에서 이 거리(m)보다 먼 결과는 서버가 버린다 (좌표를 모르면 거르지 않음)
 * @param instruction 조사 프롬프트에 넣을 재조사 지시. 첫 조사는 빈 문자열
 * @param note 재조사로 찾은 후보에 붙일 확인 메모
 */
public record ResearchAttempt(Strategy strategy, Place center, int maxDistanceM, String instruction, String note) {

	public enum Strategy {
		/** 약속 장소 주변, 사용자 조건 그대로 */
		INITIAL,
		/** 케이크·꽃다발: 출발지 주변 (오는 길에 픽업) */
		ORIGIN,
		/** 약속 장소가 속한 구·동으로 범위 확대 */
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
	static final int SAME_AREA_METERS = 1_500;

	/** 첫 조사·출발지 조사 반경. 실측: '강남역 ○○' 결과의 90%가 1.5km, 최대 2km 안 */
	static final int NEAR_RADIUS_M = 2_500;

	/** 범위 확대 반경. 실측: '강남구 케이크' 결과의 90%가 3.2km, 최대 5km 안 */
	static final int WIDE_RADIUS_M = 6_000;

	/** 추상 취향 처리 (재조사 공통). 실측: '강남역 감성 케이크'도 70곳이 나오지만 '감성'은 결과를 거르지 못한다. */
	static final String PREFERENCE_LINE = "취향 단어로 걸러지지 않았다면 다르게 푼다: 상품·메뉴처럼 구체적인 취향만 검색어에 넣고, "
			+ "분위기·스타일 같은 추상 취향은 검색어에서 빼고 사진에서 보이는 특징으로 풀어 assessPhotos 문장으로 확인한다 "
			+ "(원래 단어를 문장에 남긴다. 예: '고급스러운 분위기(넓은 테이블 간격·은은한 조명·코스 요리)')";

	public static ResearchAttempt initial(ConstraintState c) {
		return new ResearchAttempt(Strategy.INITIAL, c.meetingPlace(), NEAR_RADIUS_M, "", null);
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
			return Optional.of(new ResearchAttempt(Strategy.ORIGIN, origin, NEAR_RADIUS_M, """
					재조사: 약속 장소(%s) 주변에서는 근거를 갖춘 후보를 찾지 못했다. 이번에는 출발지(%s) 주변 %.1fkm 안에서 오는 길에 픽업할 곳을 찾는다.
					- 검색어는 '%s + 업종 키워드'로 시작한다. 이전 검색어와 다른 검색어를 쓴다. 이전 검색어: %s
					- %s
					- %s
					- 증거 규칙은 그대로 지킨다.""".formatted(meeting.name(), origin.name(), NEAR_RADIUS_M / 1000.0, origin.name(),
					used, keywordLine, PREFERENCE_LINE),
					"약속 장소 주변에서 찾지 못해 출발지(" + origin.name() + ") 주변에서 찾은 후보"));
		}
		List<String> areas = Geo.areaNames(meeting.address());
		String areaLine = areas.isEmpty() ? "약속 장소가 속한 구·동 이름이나 인근 역 이름으로 검색한다 (예: 강남역 → 강남구, 역삼동)"
				: "검색 지역은 약속 장소 주소의 " + String.join(" · ", areas) + "을(를) 쓴다 (예: '" + areas.get(0) + " "
						+ all.get(0) + "')";
		return Optional.of(new ResearchAttempt(Strategy.WIDER_AREA, meeting, WIDE_RADIUS_M, """
				재조사: 약속 장소(%s) 바로 주변에서는 근거를 갖춘 후보를 찾지 못했다. 이번에는 %.0fkm 안으로 범위를 넓혀 찾는다.
				- %s
				- 이전 검색어와 다른 검색어를 쓴다. 이전 검색어: %s
				- %s
				- %s
				- 증거 규칙은 그대로 지킨다.""".formatted(meeting.name(), WIDE_RADIUS_M / 1000.0, areaLine, used, keywordLine,
				PREFERENCE_LINE),
				"약속 장소 바로 주변에서 찾지 못해 범위를 넓혀 찾은 후보 — 이동시간을 확인해 주세요"));
	}

	/** 이전 검색어에 단어로 들어가지 않은 키워드. 모두 썼으면 전체 */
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
		Integer m = Geo.meters(a, b);
		return m == null || m > SAME_AREA_METERS;
	}

}
