package com.planner.service;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

import org.springframework.stereotype.Service;

import com.planner.domain.ConversationMessage;
import com.planner.domain.Enums.MessageRole;
import com.planner.domain.Enums.RunStatus;
import com.planner.domain.Run;
import com.planner.domain.Session;
import com.planner.planner.ConversationPlanner;

/**
 * 메시지 접수와 run 시작 (§7.1). 세션당 실행 중 run은 1개, 같은 clientRequestId는 run을 다시 만들지 않는다.
 * 실제 처리는 백그라운드에서 planner가 하고, 진행 상황은 SSE로 알린다.
 */
@Service
public class MessageService {

	static final int MAX_TEXT = 2000;

	private final SessionService sessions;

	private final SessionStore store;

	private final EventService events;

	private final ConversationPlanner planner;

	private final ExecutorService executor;

	private final Clock clock;

	public MessageService(SessionService sessions, SessionStore store, EventService events, ConversationPlanner planner,
			ExecutorService agentExecutor, Clock clock) {
		this.sessions = sessions;
		this.store = store;
		this.events = events;
		this.planner = planner;
		this.executor = agentExecutor;
		this.clock = clock;
	}

	public record Accepted(String messageId, String runId, boolean duplicate) {
	}

	public Accepted submit(String sessionId, String clientRequestId, String text) {
		if (text == null || text.isBlank() || text.length() > MAX_TEXT) {
			throw new ConflictException(422, "INVALID_INPUT", "메시지는 1~" + MAX_TEXT + "자로 입력해 주세요.");
		}
		Session s = sessions.get(sessionId);
		Object[] created = new Object[2];
		Accepted accepted = s.locked(() -> {
			if (clientRequestId != null && s.clientRequests().containsKey(clientRequestId)) {
				String[] ids = s.clientRequests().get(clientRequestId).split("\\|");
				return new Accepted(ids[0], ids[1], true);
			}
			if (s.activeRun() != null && s.activeRun().status() == RunStatus.RUNNING) {
				throw new ConflictException("RUN_ACTIVE", "이전 요청을 처리하고 있어요. 끝난 뒤 다시 보내 주세요.");
			}
			ConversationMessage m = new ConversationMessage(UUID.randomUUID().toString(), MessageRole.USER, text.strip(),
					List.of(), clock.instant());
			Run run = new Run(UUID.randomUUID().toString(), s.id(), m.id(), RunStatus.RUNNING, clock.instant(), null, null);
			s.addMessage(m);
			s.activeRun(run);
			if (clientRequestId != null) {
				s.clientRequests().put(clientRequestId, m.id() + "|" + run.runId());
			}
			store.persist(s);
			created[0] = m;
			created[1] = run;
			return new Accepted(m.id(), run.runId(), false);
		});
		if (!accepted.duplicate()) {
			Run run = (Run) created[1];
			events.publish(s, "message.created", created[0]);
			events.publish(s, "run.started", Map.of("runId", run.runId(), "messageId", run.messageId()));
			executor.submit(() -> planner.run(s, run, text.strip()));
		}
		return accepted;
	}

	public void cancel(String runId) {
		if (!planner.cancel(runId)) {
			throw new NotFoundException("RUN_NOT_FOUND", "실행 중인 요청이 없습니다.");
		}
	}

}
