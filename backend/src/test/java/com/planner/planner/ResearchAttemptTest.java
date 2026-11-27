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

	static final Place GANGNAM = new Place("강남역", null, null, 37.4979, 127.0276);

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
	}

	@Test
	void restaurantWidensAroundMeetingPlace() {
		ResearchAttempt a = ResearchAttempt.retry(Category.RESTAURANT, constraints(SINCHON), List.of()).orElseThrow();
		assertThat(a.strategy()).isEqualTo(ResearchAttempt.Strategy.WIDER_AREA);
		assertThat(a.center()).isEqualTo(GANGNAM);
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
		ResearchAttempt a = ResearchAttempt.retry(Category.FLOWER, constraints(YEOKSAM), List.of("강남역 꽃집 파스텔"))
			.orElseThrow();
		assertThat(a.instruction()).contains("꽃다발, 플라워샵, 꽃");
		assertThat(ResearchAttempt.unusedKeywords(Category.CAKE, List.of("강남역 레터링 케이크")))
			.containsExactly("레터링케이크", "주문제작케이크", "베이커리", "디저트카페");
		assertThat(ResearchAttempt.unusedKeywords(Category.RESTAURANT, List.of("맛집 레스토랑 식당 다이닝")))
			.containsExactly("맛집", "레스토랑", "식당", "다이닝");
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
