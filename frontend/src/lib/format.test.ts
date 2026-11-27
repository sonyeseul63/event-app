import { describe, expect, it } from 'vitest'

import { hhmm } from './format'

describe('hhmm', () => {
  it('한국 시각 ISO를 HH:mm으로', () => {
    expect(hhmm('2026-12-05T17:30:00+09:00')).toBe('17:30')
  })
  it('UTC로 온 값도 한국 시각으로', () => {
    expect(hhmm('2026-12-05T08:30:00Z')).toBe('17:30')
  })
  it('LocalTime 문자열', () => {
    expect(hhmm('17:30:00')).toBe('17:30')
  })
  it('값이 없으면 자리표시', () => {
    expect(hhmm(null)).toBe('--:--')
  })
})
