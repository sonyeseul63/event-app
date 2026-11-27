package com.planner.planner;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.Basis;
import com.planner.planner.RunContext.Kind;
import com.planner.planner.RunContext.Observation;

/** §7.4 증거 검증. P0에서 근거 없는 이유가 URL 검사만으로 통과했던 문제를 막는다. */
class EvidenceValidatorTest {

	RunContext ctx;

	@BeforeEach
	void setUp() {
		ctx = new RunContext("r", "s", ConstraintState.empty(), Clock.systemUTC(), Duration.ofSeconds(60), (c, l) -> {
		});
		Instant t = Instant.now();
		ctx.record(new Observation("assess:P1:0", Kind.ASSESS, "P1", "https://map.naver.com/P1", "파스텔톤 꽃 확인", "MATCH", t));
		ctx.record(new Observation("assess:P1:1", Kind.ASSESS, "P1", "https://map.naver.com/P1", "유행 여부 판단 불가", "UNKNOWN", t));
		ctx.record(new Observation("route:P1", Kind.ROUTE, "P1", "https://map.kakao.com/r", "도보 8분", null, t));
		ctx.record(new Observation("place:P2", Kind.PLACE, "P2", "https://map.naver.com/P2", "다른 장소", null, t));
	}

	static Submission.Reason r(String claim, String basis, String ref) {
		return new Submission.Reason(claim, basis, ref);
	}

	@Test
	void acceptsMatchingObservationAndFillsUrlFromServer() {
		var v = EvidenceValidator.validate("P1", List.of(r("파스텔톤 꽃다발이 많아요", "INFERRED", "assess:P1:0")), ctx);
		assertThat(v.accepted()).hasSize(1);
		assertThat(v.accepted().get(0).evidence().sourceUrl()).isEqualTo("https://map.naver.com/P1");
		assertThat(v.accepted().get(0).basis()).isEqualTo(Basis.INFERRED);
	}

	@Test
	void rejectsUnsupportedClaims() {
		var v = EvidenceValidator.validate("P1",
				List.of(r("트렌디한 장식", "INFERRED", "assess:P1:1"), // 사진 판단이 UNKNOWN
						r("약속 장소에서 가까워요", "CONFIRMED", "route:P1"), // 경로는 ESTIMATED만
						r("다른 가게 정보", "CONFIRMED", "place:P2"), // 다른 장소의 관측
						r("지어낸 근거", "CONFIRMED", "web:99"), // 존재하지 않는 관측
						r("", "INFERRED", "assess:P1:0")), // 빈 문장
				ctx);
		assertThat(v.accepted()).isEmpty();
		assertThat(v.rejected()).hasSize(5);
	}

}
