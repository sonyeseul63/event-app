package com.planner.planner;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import com.planner.config.ClockConfig;
import com.planner.config.PlannerProperties;
import com.planner.domain.Candidate;
import com.planner.domain.ConstraintState;
import com.planner.domain.ConversationMessage;
import com.planner.domain.Enums.Basis;
import com.planner.domain.Enums.CandidateStatus;
import com.planner.domain.Enums.Category;
import com.planner.domain.Enums.MessageRole;
import com.planner.domain.Enums.RunStatus;
import com.planner.domain.Evidence;
import com.planner.domain.Place;
import com.planner.domain.Run;
import com.planner.domain.Session;
import com.planner.dto.BookingCheck;
import com.planner.service.BookingService;
import com.planner.service.ConflictException;
import com.planner.service.EventService;
import com.planner.service.GeocodingService;
import com.planner.service.ItineraryService;
import com.planner.service.SelectionService;
import com.planner.service.SessionStore;
import com.planner.service.external.naver.PlaceObservation;
import com.planner.tool.IntentTool;

/**
 * Planner (F1206). 메시지 1건의 Tool 호출 흐름을 서버가 정한 순서로 실행한다.
 *
 * <pre>
 * ① 요청 해석 (LLM + recordUserIntent)
 * ② 조건 적용 (서버 규칙)        ③ 후보 연산 (선택·결정·실패)
 * ④ 영향받은 카테고리만 조사 (LLM + Tool 연쇄 호출)   ⑤ 증거 검증 (RecommendationTool 안에서)
 * ⑥ 일정 계산 (서버, 결정론적)   ⑦ 응답 작성 (LLM, 검증된 결과만)
 * </pre>
 *
 * 불필요한 Tool 호출을 막기 위해 조사는 조건이 바뀐 카테고리와 아직 후보가 없는 카테고리에만 한다.
 */
@Component
public class ConversationPlanner {

	private static final Logger log = LoggerFactory.getLogger(ConversationPlanner.class);

	static final int RECENT_TURNS = 6;

	/** 재조사는 이만큼 시간이 남았을 때만 한다 (카테고리 1회 조사 실측 40~50초) */
	static final java.time.Duration MIN_TIME_FOR_RETRY = java.time.Duration.ofSeconds(45);

	private final IntentInterpreter interpreter;

	private final CategoryResearchPlanner researcher;

	private final ReplyWriter replyWriter;

	private final SelectionService selection;

	private final ItineraryService itinerary;

	private final GeocodingService geocoding;

	private final BookingService booking;

	private final SessionStore store;

	private final EventService events;

	private final PlannerProperties properties;

	private final ObservationRegistry observations;

	private final ObjectProvider<Tracer> tracer;

	private final Clock clock;

	private final Map<String, RunContext> active = new ConcurrentHashMap<>();

	public ConversationPlanner(IntentInterpreter interpreter, CategoryResearchPlanner researcher,
			ReplyWriter replyWriter, SelectionService selection, ItineraryService itinerary, GeocodingService geocoding,
			BookingService booking, SessionStore store, EventService events, PlannerProperties properties, ObservationRegistry observations,
			ObjectProvider<Tracer> tracer, Clock clock) {
		this.interpreter = interpreter;
		this.researcher = researcher;
		this.replyWriter = replyWriter;
		this.selection = selection;
		this.itinerary = itinerary;
		this.geocoding = geocoding;
		this.booking = booking;
		this.store = store;
		this.events = events;
		this.properties = properties;
		this.observations = observations;
		this.tracer = tracer;
		this.clock = clock;
	}

	public boolean cancel(String runId) {
		RunContext ctx = active.get(runId);
		if (ctx == null) {
			return false;
		}
		ctx.cancel();
		return true;
	}

	public void run(Session s, Run run, String text) {
		RunContext ctx = new RunContext(run.runId(), s.id(), s.locked(s::constraints), clock,
				properties.agent().runTimeout(), (cat, label) -> progress(s, run, cat, label));
		active.put(run.runId(), ctx);
		String[] traceId = new String[1];
		try {
			RunStatus status = Observation.createNotStarted("planner.run", observations)
				.highCardinalityKeyValue("session.id", s.id())
				.highCardinalityKeyValue("run.id", run.runId())
				.observe(() -> {
					Tracer t = tracer.getIfAvailable();
					Span span = t == null ? null : t.currentSpan();
					traceId[0] = span == null ? null : span.context().traceId();
					return execute(s, run, text, ctx);
				});
			finish(s, run, status, traceId[0], null);
		}
		catch (com.planner.planner.ModelUnavailableException e) {
			reply(s, "LLM 설정이 필요해요. 관리자에게 GMS 키 설정을 확인해 달라고 요청해 주세요.", List.of());
			finish(s, run, RunStatus.FAILED, traceId[0], "CONFIG_REQUIRED");
		}
		catch (RuntimeException e) {
			log.error("run {} failed", run.runId(), e);
			reply(s, "처리 중 문제가 생겼어요. 같은 요청을 다시 보내 주세요.", List.of());
			finish(s, run, RunStatus.FAILED, traceId[0], "UNAVAILABLE");
		}
		finally {
			active.remove(run.runId());
		}
	}

	private RunStatus execute(Session s, Run run, String text, RunContext ctx) {
		// ① 요청 해석
		ctx.progress(null, "요청을 이해하는 중");
		ConstraintState before = s.locked(s::constraints);
		List<Candidate> candidatesBefore = s.locked(s::candidates);
		IntentTool.Args args = interpreter.interpret(text, before, candidatesBefore, recentTurns(s));
		if (ctx.cancelled()) {
			return RunStatus.CANCELLED;
		}

		// ② 조건 적용 + ③ 후보 연산
		List<String> lines = new ArrayList<>();
		Set<Category> research = EnumSet.noneOf(Category.class);
		Set<Category> constraintDriven = EnumSet.noneOf(Category.class);
		boolean[] changed = new boolean[1];
		List<SelectionService.BookingRequest> bookingChecks = new ArrayList<>();
		s.locked(() -> {
			ConstraintApplier.Applied a = ConstraintApplier.apply(s.constraints(), args.ops(), text, geocoding::geocode);
			s.constraints(a.state());
			changed[0] = a.changed();
			lines.addAll(a.issues());
			research.addAll(a.research());
			constraintDriven.addAll(a.research());
			for (IntentTool.Op op : a.candidateOps()) {
				SelectionService.OpResult r = selection.apply(s, op);
				if (r.reply() != null) {
					lines.add(r.reply());
				}
				if (r.research() != null) {
					research.add(r.research());
				}
				if (r.bookingCheck() != null) {
					bookingChecks.add(r.bookingCheck());
				}
			}
			// 아직 후보가 없는 카테고리는 처음 조사한다. 결정한 카테고리는 다시 조사하지 않는다 (D11).
			for (Category c : s.constraints().categories()) {
				boolean none = s.candidates().stream().noneMatch(x -> x.category() == c && x.status() != CandidateStatus.REJECTED);
				if (none) {
					research.add(c);
				}
			}
			research.removeIf(c -> s.candidates()
				.stream()
				.anyMatch(x -> x.category() == c && x.status() == CandidateStatus.CONFIRMED));
			itinerary.recompute(s);
			store.persist(s);
			return null;
		});
		ConstraintState now = s.locked(s::constraints);
		if (changed[0] || now.version() != before.version()) {
			events.publish(s, "constraints.updated", now);
		}
		events.publish(s, "itinerary.updated", s.locked(() -> s.itinerary() == null ? (Object) Map.of() : s.itinerary()));

		// 예약 시간 조회는 브라우저를 쓰므로 세션 lock 밖에서 실행한다 (선택 PATCH를 막지 않게)
		for (SelectionService.BookingRequest b : bookingChecks) {
			ctx.progress(b.candidate().category(), "예약 페이지 확인 중");
			lines.add(describeBooking(s, b));
		}

		if (!research.isEmpty() && now.meetingPlace() == null) {
			lines.add("어느 지역에서 만나시나요? 약속 장소를 알려 주시면 그 주변에서 찾아볼게요.");
			research.clear();
		}
		if (research.isEmpty()) {
			String replyText = joinReply(args.reply(), lines);
			if (replyText.isBlank()) {
				replyText = now.categories().isEmpty() ? "꽃다발, 케이크, 식당 중 무엇을 준비할까요?" : "알겠어요.";
			}
			reply(s, replyText, List.of());
			return RunStatus.SUCCEEDED;
		}

		// ④ 카테고리 조사 (현재 순차 실행, 카테고리 단위 관측 구간으로 나눠 병렬 전환에 대비)
		ctx.constraints(now);
		Map<Category, List<Candidate>> found = new LinkedHashMap<>();
		boolean partial = false;
		for (Category category : List.of(Category.FLOWER, Category.CAKE, Category.RESTAURANT)) {
			if (!research.contains(category)) {
				continue;
			}
			if (ctx.shouldStop()) {
				partial = true;
				break;
			}
			Set<String> rejectedNames = s.locked(() -> s.candidates()
				.stream()
				.filter(x -> x.category() == category && x.status() == CandidateStatus.REJECTED)
				.map(x -> x.place().name())
				.collect(Collectors.toSet()));
			ResearchState first = researcher.research(ctx, category, rejectedNames);
			ResearchState state = first;
			String retryNote = null;
			// 재계획: 검증을 통과한 후보가 0곳이면 서버가 정한 범위로 카테고리당 1번만 다시 조사한다
			if (first.accepted().isEmpty() && canRetry(ctx)) {
				java.util.Optional<ResearchAttempt> retry = ResearchAttempt.retry(category, ctx.constraints(),
						first.queries());
				if (retry.isPresent()) {
					ResearchAttempt attempt = retry.get();
					ctx.progress(category, attempt.progressLabel(categoryLabel(category)));
					state = researcher.research(ctx, category, rejectedNames, attempt);
					retryNote = attempt.note();
					lines.add(retryLine(category, attempt, !state.accepted().isEmpty()));
				}
			}
			partial |= !state.submitted();
			ResearchState used = state;
			String note = retryNote;
			List<Candidate> saved = s.locked(() -> save(s, category, used, constraintDriven.contains(category), note));
			saved.forEach(c -> events.publish(s, "candidate.upserted", c));
			found.put(category, saved);
		}
		if (ctx.cancelled()) {
			return RunStatus.CANCELLED;
		}

		// ⑥ 일정 계산
		s.locked(() -> {
			itinerary.recompute(s);
			store.persist(s);
			return null;
		});
		events.publish(s, "itinerary.updated", s.locked(() -> s.itinerary() == null ? (Object) Map.of() : s.itinerary()));

		// ⑦ 응답 작성
		ctx.progress(null, "추천 정리 중");
		String summary = summarize(found, lines, partial);
		String fallback = fallback(found, lines, partial);
		List<String> ids = found.values().stream().flatMap(List::stream).map(Candidate::id).toList();
		reply(s, replyWriter.write(summary, fallback), ids);
		return partial ? RunStatus.PARTIAL : RunStatus.SUCCEEDED;
	}

	private boolean canRetry(RunContext ctx) {
		return !ctx.shouldStop() && ctx.remaining().compareTo(MIN_TIME_FOR_RETRY) >= 0
				&& ctx.serpCalls() < properties.serpapi().maxCallsPerRun();
	}

	static String retryLine(Category category, ResearchAttempt attempt, boolean found) {
		String label = categoryLabel(category);
		String where = attempt.strategy() == ResearchAttempt.Strategy.ORIGIN
				? "출발지(" + attempt.center().name() + ") 주변에서" : "범위를 넓혀";
		return found ? label + "는 약속 장소 바로 주변에서 찾지 못해 " + where + " 다시 찾았어요."
				: label + "는 " + where + " 다시 찾아봤지만 근거를 갖춘 후보를 찾지 못했어요. 취향이나 지역을 조금 바꿔 말씀해 주세요.";
	}

	/**
	 * 검증을 통과한 결과를 후보로 저장한다. 같은 장소는 기존 후보를 갱신한다.
	 *
	 * @param retryNote 재조사로 찾은 후보에 붙일 확인 메모 (첫 조사면 null)
	 */
	private List<Candidate> save(Session s, Category category, ResearchState state, boolean constraintDriven,
			String retryNote) {
		long version = s.constraints().version();
		LocalDate today = LocalDate.now(clock.withZone(ClockConfig.SEOUL));
		List<Candidate> out = new ArrayList<>();
		Set<String> keep = new java.util.HashSet<>();
		// 취향 일치 단계 순으로 번호를 매긴다 (확인됨 → 일부 → 미확인 → 사진 미확인)
		List<ResearchState.Accepted> ordered = state.accepted()
			.stream()
			.sorted(java.util.Comparator.comparingInt(x -> com.planner.domain.Enums.PreferenceFit.rank(x.fit())))
			.toList();
		for (ResearchState.Accepted a : ordered) {
			PlaceObservation p = a.place();
			String id = Candidate.idOf(category, p.placeId());
			keep.add(id);
			Candidate.OpeningHours hours = p.opening().recognized()
					? new Candidate.OpeningHours(p.opening().open(), p.opening().pickupDeadline(), p.opening().raw(),
							Basis.ESTIMATED, new Evidence(p.link(), clock.instant(), "조회 시점(오늘) 기준 영업 정보"))
					: null;
			List<String> notes = new ArrayList<>();
			if (retryNote != null) {
				notes.add(retryNote);
			}
			notes.addAll(a.notes());
			if (hours == null) {
				notes.add("영업시간 미확인 — 링크에서 확인");
			}
			Candidate existing = s.candidate(id);
			Candidate c = existing != null && existing.status() != CandidateStatus.REJECTED
					? existing.refreshed(a.reasons(), notes, hours, version, a.fit())
					: new Candidate(id, category, s.nextDisplayNo(),
							new Place(p.name(), p.link(), p.address(), p.lat(), p.lng()), p.bookingLink(), a.reasons(), notes,
							hours, CandidateStatus.SUGGESTED, null, version, 1, a.fit());
			s.putCandidate(c);
			s.putOpening(id, p.opening(), today);
			out.add(c);
		}
		if (constraintDriven) {
			// 조건이 바뀌었는데 새 결과에 없는 선택 후보는 자동 교체하지 않고 재확인 표시만 한다 (AC-10)
			for (Candidate c : s.candidates()) {
				if (c.category() == category && c.status() == CandidateStatus.SELECTED && !keep.contains(c.id())) {
					Candidate review = c.withStatus(CandidateStatus.NEEDS_REVIEW, c.scheduledTime());
					s.putCandidate(review);
					out.add(review);
				}
			}
		}
		store.persist(s);
		return out;
	}

	private String describeBooking(Session s, SelectionService.BookingRequest b) {
		Candidate c = b.candidate();
		try {
			BookingCheck r = booking.check(s, c.id(), b.date(), null, null);
			String head = c.displayNo() + "번 " + c.place().name() + " · " + r.requestedDate() + " 예약 페이지 확인 결과";
			if (!r.timeOptions().isEmpty()) {
				return head + ": " + String.join(", ", r.timeOptions()) + " (지금 확인한 관측값이며 예약 확정이 아니에요)";
			}
			if (!r.products().isEmpty() && "PRODUCT_SELECTION_REQUIRED".equals(r.status())) {
				return head + ": 예약 상품이 여러 개예요 ("
						+ r.products().stream().limit(5).map(p -> p.name()).collect(Collectors.joining(", "))
						+ "). 어떤 상품으로 볼지 알려 주세요.";
			}
			return head + ": " + r.message();
		}
		catch (ConflictException | com.planner.service.NotFoundException e) {
			return e.getMessage();
		}
	}

	static String summarize(Map<Category, List<Candidate>> found, List<String> lines, boolean partial) {
		StringBuilder b = new StringBuilder();
		found.forEach((cat, list) -> {
			b.append("## ").append(cat).append('\n');
			List<Candidate> fresh = list.stream().filter(c -> c.status() != CandidateStatus.NEEDS_REVIEW).toList();
			if (fresh.isEmpty()) {
				b.append("- 조건에 맞는 후보를 찾지 못함\n");
			}
			for (Candidate c : fresh) {
				b.append("- ").append(c.displayNo()).append("번 ").append(c.place().name());
				if (c.preferenceFit() != null) {
					b.append(" [취향 ").append(fitLabel(c.preferenceFit())).append("]");
				}
				b.append(": ");
				b.append(c.reasons().stream().map(r -> r.claim() + "(" + r.basis() + ")").collect(Collectors.joining("; ")));
				if (!c.notes().isEmpty()) {
					b.append(" / 확인 필요: ").append(String.join(", ", c.notes()));
				}
				b.append('\n');
			}
			list.stream()
				.filter(c -> c.status() == CandidateStatus.NEEDS_REVIEW)
				.forEach(c -> b.append("- 기존 선택 ").append(c.place().name()).append("은 새 조건으로 재확인 필요\n"));
		});
		if (!lines.isEmpty()) {
			b.append("## 처리한 요청\n");
			lines.forEach(l -> b.append("- ").append(l).append('\n'));
		}
		if (partial) {
			b.append("## 참고\n- 시간·호출 한도로 일부만 조사함\n");
		}
		return b.toString();
	}

	static String fallback(Map<Category, List<Candidate>> found, List<String> lines, boolean partial) {
		List<String> out = new ArrayList<>(lines);
		found.forEach((cat, list) -> {
			long n = list.stream().filter(c -> c.status() != CandidateStatus.NEEDS_REVIEW).count();
			out.add(n == 0 ? categoryLabel(cat) + " 후보를 찾지 못했어요." : categoryLabel(cat) + " 후보 " + n + "곳을 찾았어요.");
		});
		if (partial) {
			out.add("시간 제한으로 일부만 확인했어요.");
		}
		out.add("마음에 드는 후보를 골라 주세요.");
		return String.join(" ", out);
	}

	static String fitLabel(com.planner.domain.Enums.PreferenceFit f) {
		return switch (f) {
			case MATCH -> "사진으로 확인됨";
			case PARTIAL -> "일부 확인됨";
			case UNKNOWN -> "사진으로 확인 못 함";
			case NOT_CHECKED -> "사진 미확인";
		};
	}

	private static String categoryLabel(Category c) {
		return switch (c) {
			case FLOWER -> "꽃다발";
			case CAKE -> "케이크";
			case RESTAURANT -> "식당";
		};
	}

	private static String joinReply(String llmReply, List<String> lines) {
		List<String> parts = new ArrayList<>();
		if (llmReply != null && !llmReply.isBlank()) {
			parts.add(llmReply.strip());
		}
		parts.addAll(lines);
		return String.join("\n", parts);
	}

	private List<Message> recentTurns(Session s) {
		List<ConversationMessage> all = s.locked(s::messages);
		// 마지막 메시지는 지금 처리 중인 사용자 메시지이므로 제외한다
		List<ConversationMessage> prior = all.isEmpty() ? all : all.subList(0, all.size() - 1);
		return prior.subList(Math.max(0, prior.size() - RECENT_TURNS), prior.size())
			.stream()
			.map(m -> m.role() == MessageRole.USER ? (Message) new UserMessage(m.text()) : new AssistantMessage(m.text()))
			.toList();
	}

	private void reply(Session s, String text, List<String> candidateIds) {
		ConversationMessage m = new ConversationMessage(UUID.randomUUID().toString(), MessageRole.ASSISTANT, text,
				candidateIds, clock.instant());
		s.locked(() -> {
			s.addMessage(m);
			store.persist(s);
			return null;
		});
		events.publish(s, "message.completed", m);
	}

	private void progress(Session s, Run run, Category category, String label) {
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("runId", run.runId());
		data.put("category", category == null ? null : category.name());
		data.put("label", label);
		events.publish(s, "run.progress", data);
	}

	private void finish(Session s, Run run, RunStatus status, String traceId, String errorCode) {
		Run done = new Run(run.runId(), run.sessionId(), run.messageId(), status, run.startedAt(), clock.instant(), traceId);
		s.locked(() -> {
			s.activeRun(done);
			return null;
		});
		String type = switch (status) {
			case FAILED -> "run.failed";
			case CANCELLED -> "run.cancelled";
			default -> "run.completed";
		};
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("runId", run.runId());
		data.put("status", status.name());
		data.put("error", errorCode);
		events.publish(s, type, data);
	}

}
