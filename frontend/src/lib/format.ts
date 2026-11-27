import type { Basis, CandidateStatus, Category, ItineraryStep } from '../api/types'

export const CATEGORY_LABEL: Record<Category, string> = { FLOWER: '꽃다발', CAKE: '케이크', RESTAURANT: '식당' }
export const CATEGORY_ICON: Record<Category, string> = { FLOWER: '🌷', CAKE: '🎂', RESTAURANT: '🍽' }

export const BASIS_LABEL: Record<Basis, string> = { CONFIRMED: '확인됨', INFERRED: '판단', ESTIMATED: '추정' }

export const STATUS_LABEL: Record<CandidateStatus, string> = {
  SUGGESTED: '추천',
  SELECTED: '선택함',
  CONFIRMED: '결정함',
  NEEDS_REVIEW: '재확인 필요',
  REJECTED: '제외',
}

/** "2026-12-05T17:30:00+09:00" 또는 "17:30:00" → "17:30" */
export function hhmm(value: string | null | undefined): string {
  if (!value) return '--:--'
  const m = value.match(/(\d{2}):(\d{2})(?::\d{2})?(?:\.\d+)?(?:[+-]\d{2}:\d{2}|Z)?$/)
  if (value.includes('T')) {
    const d = new Date(value)
    return d.toLocaleTimeString('ko-KR', { hour: '2-digit', minute: '2-digit', hour12: false, timeZone: 'Asia/Seoul' })
  }
  return m ? `${m[1]}:${m[2]}` : value
}

export function dateTimeLabel(iso: string | null): string {
  if (!iso) return '미정'
  return new Date(iso).toLocaleString('ko-KR', {
    month: 'long',
    day: 'numeric',
    weekday: 'short',
    hour: 'numeric',
    minute: '2-digit',
    timeZone: 'Asia/Seoul',
  })
}

export function checkedAtLabel(iso: string): string {
  return new Date(iso).toLocaleString('ko-KR', {
    month: 'numeric',
    day: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
    timeZone: 'Asia/Seoul',
  })
}

export function stepLabel(s: ItineraryStep): string {
  if (s.kind === 'DEPART') return `${s.placeName} 출발`
  if (s.kind === 'ARRIVE') return `${s.placeName} 도착`
  return `${s.category ? CATEGORY_LABEL[s.category] : ''} 픽업 · ${s.placeName}`
}

export function stepSourceLabel(s: ItineraryStep): string {
  return s.timeSource === 'USER_CONFIRMED' ? '내가 정한 시각' : s.timeSource === 'APPOINTMENT' ? '약속 시각' : '권장'
}
