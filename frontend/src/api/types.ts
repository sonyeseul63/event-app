// 백엔드 domain/dto 와 같은 모양 (명세 §6.1)

export type Category = 'FLOWER' | 'CAKE' | 'RESTAURANT'
export type CandidateStatus = 'SUGGESTED' | 'SELECTED' | 'CONFIRMED' | 'NEEDS_REVIEW' | 'REJECTED'
export type Basis = 'CONFIRMED' | 'INFERRED' | 'ESTIMATED'
/** 사진 판단으로 본 취향 일치 단계 (취향이 없으면 null) */
export type PreferenceFit = 'MATCH' | 'PARTIAL' | 'UNKNOWN' | 'NOT_CHECKED'
export type RunStatus = 'RUNNING' | 'SUCCEEDED' | 'PARTIAL' | 'FAILED' | 'CANCELLED'

export interface Place {
  name: string
  link: string | null
  address: string | null
  lat: number | null
  lng: number | null
}

export interface Evidence {
  sourceUrl: string
  checkedAt: string
  summary: string
}

export interface Reason {
  claim: string
  basis: Basis
  evidence: Evidence
  observationRef: string
}

export interface Candidate {
  id: string
  category: Category
  displayNo: number
  place: Place
  bookingLink: string | null
  reasons: Reason[]
  notes: string[]
  openingHours: { open: string | null; close: string | null; raw: string; basis: Basis; evidence: Evidence } | null
  status: CandidateStatus
  scheduledTime: { value: string; source: 'SUGGESTED' | 'USER_CONFIRMED' } | null
  evaluatedConstraintVersion: number
  version: number
  preferenceFit: PreferenceFit | null
}

export interface ConstraintState {
  version: number
  purpose: string | null
  appointmentAt: string | null
  origin: Place | null
  meetingPlace: Place | null
  travelMode: 'WALK' | 'TRANSIT' | null
  categories: Category[]
  preferences: Record<string, string[]>
  hardConstraints: Record<string, string[]>
  excludedPlaces: Partial<Record<Category, string[]>>
}

export interface ItineraryStep {
  kind: 'DEPART' | 'PICKUP' | 'ARRIVE'
  category: Category | null
  placeName: string
  time: string | null
  timeSource: 'COMPUTED' | 'USER_CONFIRMED' | 'APPOINTMENT'
  basis: string[]
  warnings: string[]
}

export interface Itinerary {
  computedAt: string
  constraintVersion: number
  steps: ItineraryStep[]
  partial: boolean
}

export interface Run {
  runId: string
  sessionId: string
  messageId: string
  status: RunStatus
  startedAt: string
  endedAt: string | null
  traceId: string | null
}

export interface Message {
  id: string
  role: 'USER' | 'ASSISTANT'
  text: string
  candidateIds: string[]
  createdAt: string
}

export interface Snapshot {
  sessionId: string
  constraints: ConstraintState
  messages: Message[]
  candidates: Candidate[]
  itinerary: Itinerary | null
  activeRun: Run | null
  lastSeq: number
}

export interface ApiError {
  code: string
  message: string
}

/** 예약 가능 시간 조회 결과 (§8.4). 조회 시각 기준 관측이며 예약 확정이 아니다. */
export interface BookingCheckResult {
  status: 'OBSERVED_TIMES' | 'NO_TIMES' | 'PRODUCT_SELECTION_REQUIRED' | 'PROVIDER_UNSUPPORTED' | 'ACCESS_RESTRICTED' | 'PARSE_CHANGED' | 'TIMEOUT'
  requestedDate: string | null
  partySize: number | null
  products: { name: string; price: string | null; link: string }[]
  timeOptions: string[]
  dateVerified: boolean
  checkedAt: string
  sourceUrl: string | null
  message: string
}
