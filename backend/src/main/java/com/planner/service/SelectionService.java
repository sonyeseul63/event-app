package com.planner.service;

import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.planner.domain.Candidate;
import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.CandidateStatus;
import com.planner.domain.Enums.Category;
import com.planner.domain.Enums.TimeSource;
import com.planner.domain.Session;
import com.planner.tool.IntentTool.Op;

/**
 * 후보 선택·결정·시간 입력·실패 처리 (§6.2). 카드 버튼(PATCH)과 대화 연산이 모두 이 서비스를 거친다 (D10).
 * 결정(CONFIRMED)은 예약이 아니라 "더 찾지 마"라는 잠금이다 (D11).
 */
@Service
public class SelectionService {

	private final SessionStore store;

	private final EventService events;

	private final ItineraryService itinerary;

	public SelectionService(SessionStore store, EventService events, ItineraryService itinerary) {
		this.store = store;
		this.events = events;
		this.itinerary = itinerary;
	}

	/**
	 * 대화 연산 처리 결과. reply는 사용자에게 보여줄 한 줄, research는 다시 조사할 카테고리,
	 * bookingCheck는 세션 lock 밖에서 실행할 예약 시간 조회(CHECK_BOOKING).
	 */
	public record OpResult(String reply, Category research, BookingRequest bookingCheck) {

		public OpResult(String reply, Category research) {
			this(reply, research, null);
		}

	}

	/** @param date 사용자가 말한 날짜 (없으면 약속 날짜) */
	public record BookingRequest(Candidate candidate, String date) {
	}

	/** PATCH /candidates/{id}/selection */
	public Candidate change(Session s, String candidateId, CandidateStatus target, String time, Boolean userArranged,
			Long expectedVersion) {
		Candidate result = s.locked(() -> {
			Candidate c = s.candidate(candidateId);
			if (c == null) {
				throw new NotFoundException("CANDIDATE_NOT_FOUND", "후보를 찾을 수 없습니다.");
			}
			if (expectedVersion != null && expectedVersion != c.version()) {
				throw new ConflictException("VERSION_CONFLICT", "다른 곳에서 먼저 변경됐어요. 최신 상태를 다시 불러와 주세요.");
			}
			Candidate next = transition(s, c, target, parseTime(time), Boolean.TRUE.equals(userArranged));
			itinerary.recompute(s);
			store.persist(s);
			return next;
		});
		events.publish(s, "candidate.statusChanged", result);
		events.publish(s, "itinerary.updated", s.itinerary() == null ? Map.of() : s.itinerary());
		return result;
	}

	/** 대화 연산(SELECT_CANDIDATE 등). 세션 lock 안에서 호출된다. */
	public OpResult apply(Session s, Op op) {
		String kind = op.op().toUpperCase();
		Optional<Candidate> target = find(s, op);
		if (target.isEmpty() && !"CHECK_BOOKING".equals(kind)) {
			return new OpResult("어떤 후보를 말씀하시는지 찾지 못했어요. 카드의 번호로 알려 주세요.", null);
		}
		Candidate c = target.orElse(null);
		String name = c == null ? "" : c.displayNo() + "번 " + c.place().name();
		try {
			return switch (kind) {
				case "SELECT_CANDIDATE" -> {
					transition(s, c, CandidateStatus.SELECTED, null, false);
					yield new OpResult(label(c.category()) + "는 " + name + "(으)로 담았어요.", null);
				}
				case "UNSELECT" -> {
					transition(s, c, CandidateStatus.SUGGESTED, null, false);
					yield new OpResult(name + " 선택을 취소했어요.", null);
				}
				case "CONFIRM_CANDIDATE" -> {
					Candidate selected = c.status() == CandidateStatus.SUGGESTED
							? transition(s, c, CandidateStatus.SELECTED, null, false) : c;
					transition(s, selected, CandidateStatus.CONFIRMED, parseTime(op.time()),
							Boolean.TRUE.equals(op.userArranged()));
					yield new OpResult(name + "(으)로 결정했어요" + (op.time() != null ? " (" + op.time() + ")" : "")
							+ ". 예약·주문은 링크에서 직접 진행해 주세요.", null);
				}
				case "UPDATE_TIME" -> {
					LocalTime t = parseTime(op.time());
					if (t == null) {
						yield new OpResult("바뀐 시간을 'HH:mm' 형태로 알려 주세요.", null);
					}
					s.putCandidate(c.withStatus(c.status(), new Candidate.ScheduledTime(t, TimeSource.USER_CONFIRMED)));
					yield new OpResult(name + " 시간을 " + t + "로 바꿨어요.", null);
				}
				case "MARK_FAILED" -> {
					s.putCandidate(c.withStatus(CandidateStatus.REJECTED, null));
					exclude(s, c);
					yield new OpResult(name + " 예약이 어렵다고 기록했어요. 다른 " + label(c.category())
							+ " 가게를 찾아볼까요, 아니면 다른 시간으로 시도해 보실래요?", null);
				}
				case "REPLACE_CONFIRMED" -> {
					s.putCandidate(c.withStatus(CandidateStatus.REJECTED, null));
					exclude(s, c);
					yield new OpResult(name + " 대신 다른 " + label(c.category()) + " 후보를 찾아볼게요.", c.category());
				}
				case "CHECK_BOOKING" -> c == null
						? new OpResult("어느 후보의 예약 시간을 볼까요? 선택한 후보의 번호로 알려 주세요.", null)
						: new OpResult(null, null, new BookingRequest(c, op.value()));
				default -> new OpResult(null, null);
			};
		}
		catch (ConflictException e) {
			return new OpResult(e.getMessage(), null);
		}
	}

	/** 상태 전이 규칙 (§6.2). 카테고리당 선택·결정은 하나만. */
	Candidate transition(Session s, Candidate c, CandidateStatus target, LocalTime time, boolean userArranged) {
		CandidateStatus from = c.status();
		boolean allowed = switch (target) {
			case SELECTED -> from == CandidateStatus.SUGGESTED || from == CandidateStatus.NEEDS_REVIEW
					|| from == CandidateStatus.CONFIRMED || from == CandidateStatus.SELECTED;
			case SUGGESTED -> from == CandidateStatus.SELECTED || from == CandidateStatus.NEEDS_REVIEW;
			case CONFIRMED -> from == CandidateStatus.SELECTED || from == CandidateStatus.NEEDS_REVIEW
					|| from == CandidateStatus.CONFIRMED;
			case REJECTED -> from != CandidateStatus.REJECTED;
			case NEEDS_REVIEW -> false;
		};
		if (!allowed) {
			throw new ConflictException(422, "INVALID_TRANSITION", from + "에서 " + target + "(으)로 바꿀 수 없어요.");
		}
		if (target == CandidateStatus.SELECTED || target == CandidateStatus.CONFIRMED) {
			for (Candidate other : s.candidates()) {
				if (!other.id().equals(c.id()) && other.category() == c.category() && other.chosen()) {
					s.putCandidate(other.withStatus(CandidateStatus.SUGGESTED, other.scheduledTime()));
				}
			}
		}
		Candidate.ScheduledTime st = c.scheduledTime();
		if (target == CandidateStatus.CONFIRMED && time != null) {
			st = new Candidate.ScheduledTime(time, userArranged ? TimeSource.USER_CONFIRMED : TimeSource.SUGGESTED);
		}
		if (target == CandidateStatus.SUGGESTED || target == CandidateStatus.REJECTED) {
			st = null;
		}
		Candidate next = c.withStatus(target, st);
		s.putCandidate(next);
		return next;
	}

	private void exclude(Session s, Candidate c) {
		ConstraintState cs = s.constraints();
		Map<Category, List<String>> ex = new HashMap<>(cs.excludedPlaces());
		List<String> list = new ArrayList<>(ex.getOrDefault(c.category(), List.of()));
		if (!list.contains(c.place().name())) {
			list.add(c.place().name());
		}
		ex.put(c.category(), list);
		s.constraints(new ConstraintState(cs.version() + 1, cs.purpose(), cs.appointmentAt(), cs.origin(),
				cs.meetingPlace(), cs.travelMode(), cs.categories(), cs.preferences(), cs.hardConstraints(), ex));
	}

	private static Optional<Candidate> find(Session s, Op op) {
		if (op.candidateNo() != null) {
			return s.candidates().stream().filter(c -> c.displayNo() == op.candidateNo()).findFirst();
		}
		Category cat = com.planner.planner.ConstraintApplier.category(op.category());
		if (cat == null) {
			return Optional.empty();
		}
		// 번호 없이 카테고리로 말하면 그 카테고리의 선택·결정 후보를 가리킨다
		return s.candidates().stream().filter(c -> c.category() == cat && c.chosen()).findFirst();
	}

	static LocalTime parseTime(String time) {
		if (time == null || time.isBlank()) {
			return null;
		}
		try {
			return LocalTime.parse(time.strip().length() == 4 ? "0" + time.strip() : time.strip());
		}
		catch (DateTimeParseException e) {
			return null;
		}
	}

	static String label(Category c) {
		return switch (c) {
			case FLOWER -> "꽃다발";
			case CAKE -> "케이크";
			case RESTAURANT -> "식당";
		};
	}

}
