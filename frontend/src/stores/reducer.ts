import type { Candidate, ConstraintState, Itinerary, Message, Run, Snapshot } from '../api/types'

/** 화면이 쓰는 서버 상태. 후보는 id → 값 맵으로 두고, 카드는 id로 참조한다 (명세 §4.1). */
export interface ServerState {
  sessionId: string
  constraints: ConstraintState
  messages: Message[]
  candidates: Record<string, Candidate>
  itinerary: Itinerary | null
  activeRun: Run | null
  lastSeq: number
  progress: string | null
}

export interface SessionEvent {
  type: string
  seq: number
  data: unknown
}

export type ReduceResult = { state: ServerState; needsReload: boolean }

export function fromSnapshot(s: Snapshot): ServerState {
  return {
    sessionId: s.sessionId,
    constraints: s.constraints,
    messages: s.messages,
    candidates: Object.fromEntries(s.candidates.map((c) => [c.id, c])),
    itinerary: s.itinerary,
    activeRun: s.activeRun,
    lastSeq: s.lastSeq,
    progress: null,
  }
}

/**
 * SSE 이벤트 반영 (명세 §10.1).
 * - 이미 반영한 seq는 무시한다 (중복).
 * - seq가 건너뛰면 snapshot을 다시 읽어야 한다 (needsReload).
 * - 후보는 version이 더 큰 값만 받아들인다 (늦게 온 이벤트가 최신 선택을 덮어쓰지 않게).
 */
export function reduce(state: ServerState, e: SessionEvent): ReduceResult {
  if (e.seq <= state.lastSeq) {
    return { state, needsReload: false }
  }
  if (e.seq > state.lastSeq + 1) {
    return { state, needsReload: true }
  }
  const next: ServerState = { ...state, lastSeq: e.seq }
  switch (e.type) {
    case 'run.started':
      next.activeRun = {
        ...(state.activeRun ?? ({} as Run)),
        ...(e.data as Partial<Run>),
        status: 'RUNNING',
        sessionId: state.sessionId,
      } as Run
      next.progress = '요청을 받았어요'
      break
    case 'run.progress':
      next.progress = (e.data as { label: string }).label
      break
    case 'run.completed':
    case 'run.failed':
    case 'run.cancelled': {
      const d = e.data as { runId: string; status: Run['status'] }
      next.activeRun = state.activeRun ? { ...state.activeRun, status: d.status } : null
      next.progress = null
      break
    }
    case 'message.created':
    case 'message.completed': {
      const m = e.data as Message
      if (!state.messages.some((x) => x.id === m.id)) {
        next.messages = [...state.messages, m]
      }
      break
    }
    case 'candidate.upserted':
    case 'candidate.statusChanged': {
      const c = e.data as Candidate
      const prev = state.candidates[c.id]
      if (!prev || c.version >= prev.version) {
        next.candidates = { ...state.candidates, [c.id]: c }
      }
      break
    }
    case 'constraints.updated':
      next.constraints = e.data as ConstraintState
      break
    case 'itinerary.updated': {
      const it = e.data as Itinerary | Record<string, never>
      next.itinerary = 'steps' in it ? (it as Itinerary) : null
      break
    }
    default:
      break
  }
  return { state: next, needsReload: false }
}

/** 후보 선택 API 응답을 반영한다 (SSE보다 먼저 올 수 있음). */
export function applyCandidate(state: ServerState, c: Candidate, itinerary: Itinerary | null): ServerState {
  const prev = state.candidates[c.id]
  return {
    ...state,
    candidates: !prev || c.version >= prev.version ? { ...state.candidates, [c.id]: c } : state.candidates,
    itinerary,
  }
}
