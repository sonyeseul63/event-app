package com.planner.planner;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.Category;

/**
 * run 1건의 실행 상태. 관측 레지스트리는 증거 검증(§7.4)의 기준이며, 여기 없는 관측·URL은 증거로 인정하지 않는다.
 */
public class RunContext {

	public enum Kind {
		PLACE, HOURS, REVIEW, ASSESS, ROUTE, WEB, BOOKING
	}

	/**
	 * @param ref LLM이 이유에 적는 참조 (예: "assess:2077195995:0")
	 * @param url 증거 URL. 서버가 관측에서 채우며 LLM이 쓰지 않는다
	 * @param verdict 사진 판단이면 MATCH / MISMATCH / UNKNOWN
	 */
	public record Observation(String ref, Kind kind, String placeId, String url, String summary, String verdict,
			Instant checkedAt) {
	}

	private final String runId;

	private final String sessionId;

	private volatile ConstraintState constraints;

	private final Clock clock;

	private final Instant deadline;

	private final Map<String, Observation> observations = new ConcurrentHashMap<>();

	private final AtomicBoolean cancelled = new AtomicBoolean();

	private final AtomicInteger serpCalls = new AtomicInteger();

	private final BiConsumer<Category, String> progress;

	public RunContext(String runId, String sessionId, ConstraintState constraints, Clock clock, Duration timeout,
			BiConsumer<Category, String> progress) {
		this.runId = runId;
		this.sessionId = sessionId;
		this.constraints = constraints;
		this.clock = clock;
		this.deadline = clock.instant().plus(timeout);
		this.progress = progress;
	}

	public String runId() {
		return runId;
	}

	public String sessionId() {
		return sessionId;
	}

	public ConstraintState constraints() {
		return constraints;
	}

	/** ① 요청 해석으로 조건이 바뀐 뒤 조사 단계에 넘긴다. */
	public void constraints(ConstraintState next) {
		this.constraints = next;
	}

	public Instant now() {
		return clock.instant();
	}

	public void record(Observation o) {
		observations.put(o.ref(), o);
	}

	public Observation observation(String ref) {
		return ref == null ? null : observations.get(ref);
	}

	/** 한 장소의 특정 종류 관측 (예: 사진 판단 결과로 취향 일치 단계를 정할 때) */
	public java.util.List<Observation> observations(String placeId, Kind kind) {
		return observations.values().stream().filter(o -> kind == o.kind() && placeId.equals(o.placeId())).toList();
	}

	public int serpCalls() {
		return serpCalls.get();
	}

	public int incrementSerpCalls() {
		return serpCalls.incrementAndGet();
	}

	public void cancel() {
		cancelled.set(true);
	}

	/** 취소 요청 또는 run 타임아웃이면 true. 노드 경계에서 확인한다 (best effort). */
	public boolean shouldStop() {
		return cancelled.get() || clock.instant().isAfter(deadline);
	}

	/** run 마감까지 남은 시간 (재조사 여부 판단용) */
	public Duration remaining() {
		Duration d = Duration.between(clock.instant(), deadline);
		return d.isNegative() ? Duration.ZERO : d;
	}

	public boolean cancelled() {
		return cancelled.get();
	}

	public void progress(Category category, String label) {
		progress.accept(category, label);
	}

}
