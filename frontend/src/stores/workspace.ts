import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

import { api, ApiRequestError, eventsUrl } from '../api/client'
import type { BookingCheckResult, Candidate, CandidateStatus, Category } from '../api/types'
import { applyCandidate, fromSnapshot, reduce, type ServerState } from './reducer'

const EVENT_TYPES = [
  'run.started',
  'run.progress',
  'run.completed',
  'run.failed',
  'run.cancelled',
  'message.created',
  'message.completed',
  'candidate.upserted',
  'candidate.statusChanged',
  'constraints.updated',
  'itinerary.updated',
]

export const useWorkspace = defineStore('workspace', () => {
  const server = ref<ServerState | null>(null)
  const error = ref<string | null>(null)
  const notice = ref<string | null>(null)
  const sending = ref(false)
  /** 가운데 후보 영역에서 보고 있는 카테고리 */
  const activeCategory = ref<Category | null>(null)
  /** 같은 카테고리의 다른 후보를 고르면 잠깐 [되돌리기]를 보여준다 (명세 §5-3) */
  const undo = ref<{ previous: Candidate; label: string } | null>(null)
  /** 후보 id → 예약 가능 시간 조회 결과 (관측값, §8.4) */
  const bookingChecks = ref<Record<string, BookingCheckResult>>({})
  const checkingBooking = ref<string | null>(null)
  let source: EventSource | null = null
  let undoTimer: ReturnType<typeof setTimeout> | undefined

  const running = computed(() => server.value?.activeRun?.status === 'RUNNING')
  const candidates = computed(() => Object.values(server.value?.candidates ?? {}))

  /** 조사 대상 카테고리 + 후보가 있는 카테고리 (꽃 → 케이크 → 식당 순) */
  const categories = computed<Category[]>(() => {
    const set = new Set<Category>(server.value?.constraints.categories ?? [])
    for (const c of candidates.value) if (c.status !== 'REJECTED') set.add(c.category)
    return (['FLOWER', 'CAKE', 'RESTAURANT'] as Category[]).filter((c) => set.has(c))
  })

  /** 카테고리별 선택·결정 후보 (카테고리당 하나) */
  const chosen = computed(() => {
    const out: Partial<Record<Category, Candidate>> = {}
    for (const c of candidates.value) {
      if (c.status === 'SELECTED' || c.status === 'CONFIRMED' || c.status === 'NEEDS_REVIEW') out[c.category] = c
    }
    return out
  })

  async function open(sessionId: string) {
    close()
    error.value = null
    notice.value = null
    undo.value = null
    bookingChecks.value = {}
    activeCategory.value = null
    server.value = fromSnapshot(await api.snapshot(sessionId))
    connect(sessionId)
  }

  async function reload() {
    if (!server.value) return
    const progress = server.value.progress
    server.value = { ...fromSnapshot(await api.snapshot(server.value.sessionId)), progress }
  }

  function connect(sessionId: string) {
    // EventSource는 끊기면 Last-Event-ID를 붙여 자동 재연결한다. 연결 끊김은 실행 실패가 아니다.
    source = new EventSource(eventsUrl(sessionId))
    for (const type of EVENT_TYPES) {
      source.addEventListener(type, (ev) => {
        if (!server.value) return
        const payload = JSON.parse((ev as MessageEvent).data) as { seq: number; data: unknown }
        const r = reduce(server.value, { type, seq: payload.seq, data: payload.data })
        server.value = r.state
        if (r.needsReload) void reload()
      })
    }
  }

  function close() {
    source?.close()
    source = null
  }

  async function send(text: string) {
    if (!server.value || running.value || sending.value || !text.trim()) return
    sending.value = true
    error.value = null
    try {
      await api.sendMessage(server.value.sessionId, text.trim(), crypto.randomUUID())
    } catch (e) {
      error.value = e instanceof ApiRequestError ? e.message : '메시지를 보내지 못했어요.'
    } finally {
      sending.value = false
    }
  }

  async function cancel() {
    const runId = server.value?.activeRun?.runId
    if (runId) await api.cancelRun(runId).catch(() => undefined)
  }

  async function select(c: Candidate, status: CandidateStatus, time?: string, userArranged?: boolean) {
    if (!server.value) return
    error.value = null
    const replaced = status === 'SELECTED' && c.status === 'SUGGESTED' ? chosen.value[c.category] : undefined
    try {
      const r = await api.select(server.value.sessionId, c.id, {
        status,
        expectedVersion: c.version,
        time,
        userArranged,
      })
      server.value = applyCandidate(server.value, r.candidate, r.itinerary)
      clearTimeout(undoTimer)
      undo.value = null
      if (replaced && replaced.id !== c.id && replaced.status === 'SELECTED') {
        undo.value = { previous: replaced, label: `${replaced.place.name} 대신 ${c.place.name}을(를) 담았어요` }
        undoTimer = setTimeout(() => (undo.value = null), 8000)
      }
    } catch (e) {
      if (e instanceof ApiRequestError && e.code === 'VERSION_CONFLICT') {
        await reload()
      }
      error.value = e instanceof ApiRequestError ? e.message : '변경하지 못했어요.'
    }
  }

  /** [되돌리기]: 바로 전에 담았던 후보를 다시 선택한다 */
  async function revertSelection() {
    const u = undo.value
    if (!u || !server.value) return
    undo.value = null
    const latest = server.value.candidates[u.previous.id] ?? u.previous
    await select(latest, 'SELECTED')
  }

  /** 예약 가능 시간 조회 (선택·결정한 후보, 요청 시에만). 결과는 조회 시각 기준 관측값이다. */
  async function checkBooking(c: Candidate, date?: string, partySize?: number) {
    if (!server.value || checkingBooking.value) return
    checkingBooking.value = c.id
    notice.value = null
    try {
      const r = await api.bookingCheck(server.value.sessionId, c.id, { date, partySize })
      bookingChecks.value = { ...bookingChecks.value, [c.id]: r }
    } catch (e) {
      notice.value = e instanceof ApiRequestError ? e.message : '예약 정보를 확인하지 못했어요.'
    } finally {
      checkingBooking.value = null
    }
  }

  return {
    server,
    error,
    notice,
    sending,
    running,
    candidates,
    categories,
    chosen,
    activeCategory,
    undo,
    bookingChecks,
    checkingBooking,
    open,
    close,
    send,
    cancel,
    select,
    revertSelection,
    checkBooking,
  }
})
