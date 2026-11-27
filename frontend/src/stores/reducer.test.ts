import { describe, expect, it } from 'vitest'

import type { Candidate, Snapshot } from '../api/types'
import { applyCandidate, fromSnapshot, reduce } from './reducer'

const snapshot: Snapshot = {
  sessionId: 's1',
  constraints: {
    version: 1,
    purpose: null,
    appointmentAt: null,
    origin: null,
    meetingPlace: null,
    travelMode: null,
    categories: ['CAKE'],
    preferences: {},
    hardConstraints: {},
    excludedPlaces: {},
  },
  messages: [],
  candidates: [],
  itinerary: null,
  activeRun: null,
  lastSeq: 3,
}

const cake = (version: number, status: Candidate['status'] = 'SUGGESTED'): Candidate => ({
  id: 'CAKE-1',
  category: 'CAKE',
  displayNo: 1,
  place: { name: '케이크집', link: 'https://map.naver.com/1', address: null, lat: null, lng: null },
  bookingLink: null,
  reasons: [],
  notes: [],
  openingHours: null,
  status,
  scheduledTime: null,
  evaluatedConstraintVersion: 1,
  preferenceFit: null,
  version,
})

describe('reduce (SSE 이벤트 반영)', () => {
  it('이미 반영한 seq는 무시한다 (중복 이벤트)', () => {
    const s = fromSnapshot(snapshot)
    const r = reduce(s, { type: 'run.progress', seq: 3, data: { label: 'x' } })
    expect(r.state).toBe(s)
    expect(r.needsReload).toBe(false)
  })

  it('seq가 건너뛰면 snapshot을 다시 읽는다', () => {
    const r = reduce(fromSnapshot(snapshot), { type: 'run.progress', seq: 6, data: { label: 'x' } })
    expect(r.needsReload).toBe(true)
  })

  it('진행 문구와 run 상태를 반영한다', () => {
    let s = fromSnapshot(snapshot)
    s = reduce(s, { type: 'run.started', seq: 4, data: { runId: 'r1', messageId: 'm1' } }).state
    expect(s.activeRun?.status).toBe('RUNNING')
    s = reduce(s, { type: 'run.progress', seq: 5, data: { label: '케이크 후보 찾는 중' } }).state
    expect(s.progress).toBe('케이크 후보 찾는 중')
    s = reduce(s, { type: 'run.completed', seq: 6, data: { runId: 'r1', status: 'SUCCEEDED' } }).state
    expect(s.activeRun?.status).toBe('SUCCEEDED')
    expect(s.progress).toBeNull()
  })

  it('늦게 온 이전 버전 후보가 최신 선택을 덮어쓰지 않는다', () => {
    let s = applyCandidate(fromSnapshot(snapshot), cake(3, 'SELECTED'), null)
    s = reduce(s, { type: 'candidate.upserted', seq: 4, data: cake(2) }).state
    expect(s.candidates['CAKE-1'].status).toBe('SELECTED')
  })

  it('같은 메시지는 한 번만 추가한다', () => {
    let s = fromSnapshot(snapshot)
    const m = { id: 'm1', role: 'ASSISTANT', text: 'hi', candidateIds: [], createdAt: '' }
    s = reduce(s, { type: 'message.completed', seq: 4, data: m }).state
    s = reduce(s, { type: 'message.completed', seq: 5, data: m }).state
    expect(s.messages).toHaveLength(1)
  })

  it('빈 일정 이벤트는 일정을 비운다', () => {
    const s = reduce(fromSnapshot(snapshot), { type: 'itinerary.updated', seq: 4, data: {} }).state
    expect(s.itinerary).toBeNull()
  })
})
