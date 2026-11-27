package com.planner.planner;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.Category;
import com.planner.domain.Place;
import com.planner.tool.IntentTool.Op;

class ConstraintApplierTest {

	static Op op(String op, String field, String category, String value) {
		return new Op(op, field, category, value, null, null, null, null);
	}

	static Optional<Place> geo(String text) {
		return Optional.of(new Place(text, null, null, 37.5, 127.0));
	}

	@Test
	void firstMessageSetsMeetingPlaceAndCategories() {
		var a = ConstraintApplier.apply(ConstraintState.empty(),
				List.of(op("SET", "meetingPlace", null, "강남역"), op("SET", "appointmentAt", null, "2026-12-05T18:00"),
						op("ADD", "category", "CAKE", null), op("ADD", "preference", "CAKE", "파스텔톤")),
				"강남역에서 12월 5일 6시, 파스텔톤 케이크", ConstraintApplierTest::geo);
		assertThat(a.changed()).isTrue();
		assertThat(a.state().version()).isEqualTo(1);
		assertThat(a.state().meetingPlace().hasLocation()).isTrue();
		assertThat(a.state().appointmentAt().toLocalTime()).isEqualTo(LocalTime.of(18, 0));
		assertThat(a.state().appointmentAt().getOffset().getTotalSeconds()).isEqualTo(9 * 3600);
		assertThat(a.state().preferences().get("CAKE")).containsExactly("파스텔톤");
		assertThat(a.research()).containsExactly(Category.CAKE);
	}

	@Test
	void timeOnlyChangeRecomputesScheduleWithoutResearch() {
		var base = ConstraintApplier.apply(ConstraintState.empty(),
				List.of(op("SET", "meetingPlace", null, "강남역"), op("ADD", "category", "FLOWER", null)), "", ConstraintApplierTest::geo)
			.state();
		var a = ConstraintApplier.apply(base, List.of(op("SET", "appointmentAt", null, "2026-12-05T19:00")), "7시로 바꿔",
				ConstraintApplierTest::geo);
		assertThat(a.scheduleChanged()).isTrue();
		assertThat(a.research()).isEmpty();
	}

	@Test
	void onlyChangedCategoryIsResearched() {
		var base = ConstraintApplier.apply(ConstraintState.empty(),
				List.of(op("SET", "meetingPlace", null, "강남역"), op("ADD", "category", "FLOWER", null),
						op("ADD", "category", "RESTAURANT", null)),
				"", ConstraintApplierTest::geo)
			.state();
		var a = ConstraintApplier.apply(base, List.of(op("ADD", "preference", "RESTAURANT", "조용한 곳")), "식당은 조용한 곳으로",
				ConstraintApplierTest::geo);
		assertThat(a.research()).containsExactly(Category.RESTAURANT);
	}

	@Test
	void replaceConfirmedRequiresExplicitQuoteInMessage() {
		Op noQuote = new Op("REPLACE_CONFIRMED", null, "CAKE", null, null, null, null, "케이크");
		var rejected = ConstraintApplier.apply(ConstraintState.empty(), List.of(noQuote), "케이크 별로야",
				ConstraintApplierTest::geo);
		assertThat(rejected.candidateOps()).isEmpty();
		assertThat(rejected.issues()).isNotEmpty();

		Op quoted = new Op("REPLACE_CONFIRMED", null, "CAKE", null, null, null, null, "다른 데로 바꿔줘");
		var ok = ConstraintApplier.apply(ConstraintState.empty(), List.of(quoted), "케이크 다른 데로 바꿔줘",
				ConstraintApplierTest::geo);
		assertThat(ok.candidateOps()).hasSize(1);
	}

	@Test
	void invalidDateAndUnknownOpsAreNotApplied() {
		var a = ConstraintApplier.apply(ConstraintState.empty(),
				List.of(op("SET", "appointmentAt", null, "내일 저녁쯤"), op("DROP_TABLE", "x", null, "y")), "",
				ConstraintApplierTest::geo);
		assertThat(a.changed()).isFalse();
		assertThat(a.state().version()).isZero();
		assertThat(a.issues()).hasSize(1);
	}

}
