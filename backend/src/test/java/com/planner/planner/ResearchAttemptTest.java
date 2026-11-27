package com.planner.planner;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.Category;
import com.planner.domain.Place;

/** 재조사 범위 선택 규칙 (F1206 재계획) */
class ResearchAttemptTest {

	static final Place GANGNAM = new Place("강남역", null, "서울 강남구 역삼동 858", 37.4979, 127.0276);

	static final Place SINCHON = new Place("신촌역", null, null, 37.5552, 126.9368);

	static final Place YEOKSAM = new Place("역삼역", null, null, 37.5006, 127.0364);

	static ConstraintState constraints(Place origin) {
		return new ConstraintState(1, null, null, origin, GANGNAM, null, List.of(Category.CAKE), Map.of(), Map.of(),
				Map.of());
	}

	@Test
	void pickupCategoryRetriesAroundDistantOrigin() {
		ResearchAttempt a = ResearchAttempt.retry(Category.CAKE, constraints(SINCHON), List.of("강남역 레터링 케이크")).orElseThrow();
		assertThat(a.strategy()).isEqualTo(ResearchAttempt.Strategy.ORIGIN);
		assertThat(a.center()).isEqualTo(SINCHON);
		assertThat(a.instruction()).contains("신촌역").contains("강남역 레터링 케이크");
		assertThat(a.note()).contains("출발지(신촌역)");
		assertThat(a.maxDistanceM()).isEqualTo(ResearchAttempt.NEAR_RADIUS_M);
	}

	@Test
	void restaurantWidensAroundMeetingPlace() {
		ResearchAttempt a = ResearchAttempt.retry(Category.RESTAURANT, constraints(SINCHON), List.of()).orElseThrow();
		assertThat(a.strategy()).isEqualTo(ResearchAttempt.Strategy.WIDER_AREA);
		assertThat(a.center()).isEqualTo(GANGNAM);
		// 넓힐 지역은 LLM이 짐작하지 않고 약속 장소 주소에서 뽑는다
		assertThat(a.instruction()).contains("강남구 · 역삼동").contains("6km");
		assertThat(a.maxDistanceM()).isEqualTo(ResearchAttempt.WIDE_RADIUS_M);
		assertThat(a.instruction()).contains("추상 취향은 검색어에서 빼고");
	}

	@Test
	void nearbyOrUnknownOriginWidensInstead() {
		assertThat(ResearchAttempt.retry(Category.FLOWER, constraints(YEOKSAM), List.of()).orElseThrow().strategy())
			.isEqualTo(ResearchAttempt.Strategy.WIDER_AREA);
		Place noCoords = new Place("우리 동네", null, null, null, null);
		assertThat(ResearchAttempt.retry(Category.FLOWER, constraints(noCoords), List.of()).orElseThrow().strategy())
			.isEqualTo(ResearchAttempt.Strategy.WIDER_AREA);
	}

	@Test
	void retrySuggestsKeywordsNotUsedYet() {
		ResearchAttempt a = ResearchAttempt.retry(Category.RESTAURANT, constraints(SINCHON), List.of("강남역 조용한 레스토랑"))
			.orElseThrow();
		assertThat(a.instruction()).contains("다이닝, 맛집");
		assertThat(ResearchAttempt.unusedKeywords(Category.CAKE, List.of("강남역 레터링 케이크")))
			.containsExactly("주문제작케이크", "베이커리");
		// 꽃은 키워드를 바꿔도 결과가 같아 '꽃집'만 둔다 (재조사는 범위로 바꾼다)
		assertThat(ResearchAttempt.unusedKeywords(Category.FLOWER, List.of("강남역 꽃집"))).containsExactly("꽃집");
		assertThat(ResearchAttempt.retry(Category.FLOWER, constraints(YEOKSAM), List.of("강남역 꽃집")).orElseThrow().instruction())
			.contains("'꽃집'를 그대로 쓴다");
	}

	@Test
	void noMeetingPlaceNoRetry() {
		ConstraintState c = ConstraintState.empty();
		assertThat(ResearchAttempt.retry(Category.CAKE, c, List.of())).isEmpty();
	}

	@Test
	void initialAttemptHasNoInstruction() {
		ResearchAttempt a = ResearchAttempt.initial(constraints(SINCHON));
		assertThat(a.isRetry()).isFalse();
		assertThat(a.instruction()).isEmpty();
		assertThat(a.center()).isEqualTo(GANGNAM);
	}

}
