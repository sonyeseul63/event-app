package com.planner.tool;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import com.planner.planner.ResearchState;
import com.planner.planner.RunContext;
import com.planner.planner.RunContext.Kind;
import com.planner.planner.RunContext.Observation;
import com.planner.service.PhotoAssessmentService;
import com.planner.service.external.ToolResult;
import com.planner.service.external.naver.PlaceObservation;

/** 사진 취향 판단 Tool. 사진 원본은 돌려주지 않고 판정과 근거 요약만 돌려준다 (§8.3). */
public class PhotoTool {

	private static final Logger log = LoggerFactory.getLogger(PhotoTool.class);


	static final int MAX_CHECKS_PER_CATEGORY = 2;

	private final PhotoAssessmentService service;

	private final RunContext ctx;

	private final ResearchState state;

	public PhotoTool(PhotoAssessmentService service, RunContext ctx, ResearchState state) {
		this.service = service;
		this.ctx = ctx;
		this.state = state;
	}

	@Tool(description = "findPlaces로 찾은 업체의 사진을 보고 취향 문장별로 MATCH/MISMATCH/UNKNOWN을 판단한다")
	public Map<String, Object> assessPhotos(@ToolParam(description = "findPlaces 결과의 placeId") String placeId,
			@ToolParam(description = "판단할 사용자 취향 문장 목록") List<String> clauses) {
		PlaceObservation p = state.place(placeId);
		if (p == null) {
			return Map.of("error", "UNKNOWN_PLACE", "message", "findPlaces 결과에 있는 placeId만 쓸 수 있습니다.");
		}
		if (clauses == null || clauses.isEmpty()) {
			return Map.of("error", "NO_CLAUSES");
		}
		if (state.incrementPhotoChecks() > MAX_CHECKS_PER_CATEGORY) {
			return Map.of("error", "LIMIT", "message", "사진 판단은 카테고리당 " + MAX_CHECKS_PER_CATEGORY + "곳까지입니다.");
		}
		log.info("assessPhotos run={} place={} clauses={}", ctx.runId(), p.name(), clauses);
		ctx.progress(state.category(), p.name() + " 사진으로 분위기 확인 중");
		List<String> photos = new ArrayList<>(p.userPhotos());
		photos.addAll(p.images());
		ToolResult<PhotoAssessmentService.Report> r = service.assess(state.category(), photos, clauses);
		if (!r.ok()) {
			return Map.of("error", r.error().code());
		}
		List<Map<String, String>> out = new ArrayList<>();
		List<PhotoAssessmentService.Assessment> list = r.data().assessments() == null ? List.of() : r.data().assessments();
		for (int i = 0; i < list.size(); i++) {
			PhotoAssessmentService.Assessment a = list.get(i);
			String ref = "assess:" + placeId + ":" + i;
			ctx.record(new Observation(ref, Kind.ASSESS, placeId, p.link(),
					"사진 판단(" + a.clause() + "): " + a.evidenceSummary(), a.verdict(), r.checkedAt()));
			out.add(Map.of("clause", nz(a.clause()), "verdict", nz(a.verdict()), "evidence", nz(a.evidenceSummary()), "ref",
					ref));
		}
		return Map.of("placeId", placeId, "assessments", out, "summary", nz(r.data().overallSummary()));
	}

	private static String nz(String s) {
		return s == null ? "" : s;
	}

}
