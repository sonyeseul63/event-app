package com.planner.planner;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.planner.planner.RunContext;
import com.planner.planner.RunContext.Kind;
import com.planner.domain.Enums.Basis;
import com.planner.domain.Evidence;
import com.planner.domain.Reason;

/**
 * 증거 검증 (§7.4). 이유는 이번 run에 실제로 존재하는 관측을 가리켜야 하고, 관측 종류와 basis가 맞아야 한다.
 * 사진 판단은 MATCH일 때만 이유가 된다. URL은 관측에서 서버가 채운다.
 */
public final class EvidenceValidator {

	static final int MAX_CLAIM_LENGTH = 120;

	static final Map<Kind, Set<Basis>> ALLOWED = Map.of(Kind.ASSESS, Set.of(Basis.INFERRED), Kind.REVIEW,
			Set.of(Basis.INFERRED), Kind.ROUTE, Set.of(Basis.ESTIMATED), Kind.HOURS, Set.of(Basis.CONFIRMED),
			Kind.PLACE, Set.of(Basis.CONFIRMED), Kind.BOOKING, Set.of(Basis.CONFIRMED), Kind.WEB,
			Set.of(Basis.CONFIRMED, Basis.INFERRED));

	private EvidenceValidator() {
	}

	public record Result(List<Reason> accepted, List<String> rejected) {
	}

	public static Result validate(String placeId, List<Submission.Reason> reasons, RunContext ctx) {
		List<Reason> ok = new ArrayList<>();
		List<String> rejected = new ArrayList<>();
		for (Submission.Reason r : reasons == null ? List.<Submission.Reason>of() : reasons) {
			String why = check(placeId, r, ctx);
			if (why != null) {
				rejected.add((r.claim() == null ? "" : r.claim()) + " → " + why);
				continue;
			}
			RunContext.Observation o = ctx.observation(r.observationRef());
			ok.add(new Reason(r.claim().strip(), Basis.valueOf(r.basis()),
					new Evidence(o.url(), o.checkedAt(), o.summary()), o.ref()));
		}
		return new Result(ok, rejected);
	}

	static String check(String placeId, Submission.Reason r, RunContext ctx) {
		if (r.claim() == null || r.claim().isBlank()) {
			return "이유 문장이 비어 있음";
		}
		if (r.claim().length() > MAX_CLAIM_LENGTH) {
			return "이유 문장이 너무 김";
		}
		Basis basis;
		try {
			basis = Basis.valueOf(r.basis());
		}
		catch (RuntimeException e) {
			return "basis 값이 올바르지 않음";
		}
		RunContext.Observation o = ctx.observation(r.observationRef());
		if (o == null) {
			return "이번 실행에 없는 관측 참조";
		}
		if (o.placeId() != null && !o.placeId().equals(placeId)) {
			return "다른 장소의 관측";
		}
		if (o.url() == null || o.url().isBlank()) {
			return "증거 URL 없음";
		}
		if (!ALLOWED.getOrDefault(o.kind(), Set.of()).contains(basis)) {
			return "관측 종류(" + o.kind() + ")와 basis(" + basis + ")가 맞지 않음";
		}
		if (o.kind() == Kind.ASSESS && !"MATCH".equals(o.verdict())) {
			return "사진 판단이 MATCH가 아님(" + o.verdict() + ")";
		}
		return null;
	}

}
