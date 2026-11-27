import type { ApiError, BookingCheckResult, Candidate, CandidateStatus, Itinerary, Snapshot } from './types'

export class ApiRequestError extends Error {
  readonly status: number
  readonly code: string

  constructor(status: number, code: string, message: string) {
    super(message)
    this.status = status
    this.code = code
  }
}

async function request<T>(method: string, path: string, body?: unknown): Promise<T> {
  const res = await fetch(path, {
    method,
    headers: body === undefined ? undefined : { 'Content-Type': 'application/json' },
    body: body === undefined ? undefined : JSON.stringify(body),
  })
  if (!res.ok) {
    let err: ApiError = { code: 'HTTP_' + res.status, message: '요청을 처리하지 못했어요.' }
    try {
      err = await res.json()
    } catch {
      /* 본문이 JSON이 아니면 기본 메시지 */
    }
    throw new ApiRequestError(res.status, err.code, err.message)
  }
  return res.status === 204 ? (undefined as T) : res.json()
}

export const api = {
  createSession: () => request<{ sessionId: string }>('POST', '/api/sessions'),
  snapshot: (sessionId: string) => request<Snapshot>('GET', `/api/sessions/${sessionId}`),
  sendMessage: (sessionId: string, text: string, clientRequestId: string) =>
    request<{ messageId: string; runId: string }>('POST', `/api/sessions/${sessionId}/messages`, {
      clientRequestId,
      text,
    }),
  cancelRun: (runId: string) => request<unknown>('POST', `/api/runs/${runId}/cancel`),
  select: (
    sessionId: string,
    candidateId: string,
    body: { status: CandidateStatus; expectedVersion: number; time?: string; userArranged?: boolean },
  ) =>
    request<{ candidate: Candidate; itinerary: Itinerary | null }>(
      'PATCH',
      `/api/sessions/${sessionId}/candidates/${encodeURIComponent(candidateId)}/selection`,
      body,
    ),
  bookingCheck: (sessionId: string, candidateId: string, body: { date?: string; partySize?: number }) =>
    request<BookingCheckResult>(
      'POST',
      `/api/sessions/${sessionId}/candidates/${encodeURIComponent(candidateId)}/booking-check`,
      body,
    ),
}

export const eventsUrl = (sessionId: string) => `/api/sessions/${sessionId}/events`
