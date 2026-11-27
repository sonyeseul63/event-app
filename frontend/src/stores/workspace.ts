import { defineStore } from 'pinia'
import { computed, ref } from 'vue'

import { api, ApiRequestError, eventsUrl } from '../api/client'
import type { Candidate, CandidateStatus, Category } from '../api/types'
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
  let source: EventSource | null = null

  const running = computed(() => server.value?.activeRun?.status === 'RUNNING')
  const candidates = computed(() => Object.values(server.value?.candidates ?? {}))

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
    try {
      const r = await api.select(server.value.sessionId, c.id, {
        status,
        expectedVersion: c.version,
        time,
        userArranged,
      })
      server.value = applyCandidate(server.value, r.candidate, r.itinerary)
    } catch (e) {
      if (e instanceof ApiRequestError && e.code === 'VERSION_CONFLICT') {
        await reload()
      }
      error.value = e instanceof ApiRequestError ? e.message : '변경하지 못했어요.'
    }
  }

  async function checkBooking(c: Candidate) {
    if (!server.value) return
    try {
      await api.bookingCheck(server.value.sessionId, c.id)
    } catch (e) {
      notice.value =
        e instanceof ApiRequestError && e.status === 501
          ? '예약 가능 시간 자동 조회는 준비 중이에요. 예약 페이지에서 확인해 주세요.'
          : '예약 정보를 확인하지 못했어요.'
    }
  }

  return { server, error, notice, sending, running, candidates, chosen, open, close, send, cancel, select, checkBooking }
})
