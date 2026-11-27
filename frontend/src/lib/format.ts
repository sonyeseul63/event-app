import type { Basis, BookingCheckResult, CandidateStatus, Category, ItineraryStep, PreferenceFit } from '../api/types'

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

/** "2026-12-05" → "12월 5일 (토)" */
export function dateLabel(isoDate: string): string {
  const d = new Date(`${isoDate}T12:00:00+09:00`)
  return d.toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'short', timeZone: 'Asia/Seoul' })
}

export const BOOKING_STATUS_LABEL: Record<BookingCheckResult['status'], string> = {
  OBSERVED_TIMES: '시간 확인됨',
  NO_TIMES: '선택 가능한 시간 없음',
  PRODUCT_SELECTION_REQUIRED: '예약 상품 선택 필요',
  PROVIDER_UNSUPPORTED: '자동 조회 미지원 예약처',
  ACCESS_RESTRICTED: '예약 페이지 접근 제한',
  PARSE_CHANGED: '예약 페이지 구조 변경',
  TIMEOUT: '시간 초과',
}

export const FIT_LABEL: Record<PreferenceFit, string> = {
  MATCH: '취향 확인됨',
  PARTIAL: '취향 일부 확인',
  UNKNOWN: '취향 미확인',
  NOT_CHECKED: '사진 미확인',
}

/** 정렬 순서 (작을수록 앞). 취향이 없으면 확인됨과 같은 순서 */
export function fitRank(f: PreferenceFit | null | undefined): number {
  return f == null ? 0 : ['MATCH', 'PARTIAL', 'UNKNOWN', 'NOT_CHECKED'].indexOf(f)
}
