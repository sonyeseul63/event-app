# Event Planning Agent — 구현 명세 (Spring AI 전환)

- 문서 유형: 백엔드 전환 및 MVP 구현 명세
- 대상: Spring Boot 4.1 + Spring AI 2.1 백엔드, 기존 화면 교체 시 프런트엔드
- 기준일: 2026-11-27
- 이전 문서: Spring/Vue 가정 초안 (대체됨, 이 저장소에 없음)
- 참고: 이 문서의 `*.py` 파일과 `docs/archive/python-planner/…` 경로는 이전 Python 구현(celebration-planner) 저장소 기준이며 이 저장소에는 포함되지 않는다. 이식 근거를 남기기 위해 표기만 유지한다.
- 상태: 설계 확정 + 일부 PoC 검증 완료. 검증 범위는 §13, 미검증 항목은 §14

## 1. 목적 및 범위

사용자가 **대화로** 약속 조건(목적, 날짜·시각, 출발지, 약속 장소, 취향 등)을 계속 추가·수정하면 Agent가 꽃·케이크·식당 후보를 뒤에서 조사·판단하고, **장소 + 추천 이유 + 이유의 증거(출처 링크)** 만 제시한다. 사용자는 후보를 선택·결정하고, 서버는 약속 시각과 이동시간으로 권장 픽업·예약 시각을 계산한다.

| 포함 | 제외 |
|---|---|
| 꽃·케이크·식당 3개 카테고리 조사와 추천 | 영화(CGV), 날씨 |
| 사진·리뷰를 서버 측에서 판단하고 결과·근거만 표시 | 사진·리뷰 원문 노출·저장·재배포 |
| 장소 링크 전달, 선택한 후보의 예약 가능 시간 **요청 시 조회(관측)** | 실제 예약·주문·결제, 후보 전체 일괄 크롤링 |
| 대화로만 제약 추가·삭제·변경 | 조건 편집 폼 |
| 후보 선택 / 결정(잠금) / 선택적 시간 입력 | 예약 완료 검증 |
| 약속 시각 기준 권장 픽업·예약 시각 계산 (픽업 순서 2가지 비교) | 일반 경로 최적화, 교통 실시간 반영 |
| 사용자용 진행 상태 한 줄 표시, Langfuse 상세 추적 | 자체 Execution Analytics 화면(Waterfall·집계) |
| 순차 실행 + 카테고리 단위 trace (병렬 전환 대비) | 병렬 실행 (성능 추적 단계에서 도입) |

## 2. 결정 사항

| # | 결정 | 근거 |
|---|---|---|
| D1 | 백엔드를 Python(FastAPI + LangGraph)에서 **Spring Boot 4.1 + Spring AI 2.1.0**으로 전환 | 기획 방향 수정 |
| D2 | LLM은 **GMS `gpt-6.1-sol` + Responses API** (`OpenAiResponsesChatModel`) | 이 모델은 Chat Completions에서 Tool 사용 불가 (§13) |
| D3 | Tool 루프는 **서버가 통제하는 수동 루프** (`ChatModel.call` + `ToolCallingManager.executeToolCalls`) | 한도·진행 표시·검증 삽입. Spring AI 2.1의 `ChatModel.call`은 Tool을 직접 실행하지 않음 |
| D4 | LLM의 구조화 결과는 **Tool 호출 인자로 수신** (`recordUserIntent`, `submitRecommendations`) | 검증된 Tool 호출 경로 재사용, `outputSchema` 미검증 |
| D5 | 상세 정보는 **SerpApi**(`naver_maps` / `naver` / `google`)로 수집. Playwright는 **예약 가능 시간 조회 1곳에만** 남기고, 선택한 후보에 대해 사용자가 요청할 때만 실행 | 국내 업체 데이터 확보, 크롤링 범위 최소화 |
| D15 | 영업시간은 `naver_maps`의 **상태 문구**("10:00에 영업 시작", "21:00에 영업 종료")와 휴무일 정보로 처리 (§11.1) | 요일별 영업시간 미제공. 정확도 한계는 일정에 표시 |
| D16 | 리뷰 키워드는 네이버 공식 키워드 통계 대신 **`user_reviews` 강조어 + 검색 결과 snippet**을 LLM이 요약 (`INFERRED`) | 통계 API 없음 |
| D6 | 업체 찾기는 **SerpApi `naver_maps` 1회 호출로 찾기와 상세를 함께** 처리. 네이버·카카오 공식 검색 API는 SerpApi 실패·쿼터 초과 시 대체 경로로 유지 | P0 실측: 한 번 호출에 꽃집 70곳 / 케이크 25곳과 영업 상태·예약 링크·사진이 함께 옴. 카테고리당 1회 → run당 약 3회 |
| D7 | 경로(카카오)는 **일정 계산과 증거용**으로 유지. 날씨·영화 삭제 | 권장 픽업 시각 계산에 필요 |
| D8 | 시각 계산은 **서버가 결정론적으로** 수행. LLM은 설명만 | 숫자 오류·환각 방지 |
| D9 | 관측: 사용자에게는 SSE 진행 문구, 상세는 **Langfuse(OTLP)** | 자체 분석 화면 불필요 |
| D10 | 후보 선택은 **카드 버튼과 대화 모두 허용**, 같은 서비스 함수를 거침. 제약은 대화로만 | 정확성(버튼) + 자연스러움(대화) |
| D11 | "결정"은 예약이 아닌 **잠금**. 버튼 라벨은 "이걸로 결정" | 조건 변경 시 결정한 장소 보호, 예약 오해 방지 |
| D12 | 새 화면은 **Vue 3 + TypeScript + Pinia** | SSE·후보 상태 동기화 |
| D13 | MVP 저장소는 **인메모리** (Repository 인터페이스 뒤에 숨김). 영속 DB는 도입하지 않음 | 저장 계획·로그 조회 요건 없음 (§14 Q1). 새로고침 복구는 서버 메모리로 충분, 서버 재시작 시 세션 소멸 허용 |
| D14 | 실행 로그 조회(`/api/logs`)·계획 저장(`/api/plans`)은 **기본 제외**. 요구사항 정의서가 적용되는 경우에만 추가 | 관측은 Langfuse, 결과는 오른쪽 패널로 대체 |

## 3. 현재 Python 구현 기준선과 이식 매핑

현재 구조: `START → analyze → plan → execute → validate → (replan ≤3 | confirm interrupt | respond)`. LLM은 조건 추출·검색 계획·사진 분석·FACT 응답에만 쓰이고, 나머지는 executor가 순차 호출한다. 상세 설명은 `docs/archive/python-planner/planner-architecture.md`, `docs/archive/python-planner/tool-spec.md` 참고.

| 현재 (Python) | 처리 | Spring 대응 |
|---|---|---|
| `GMSModel.analyze` (조건 patch 추출) | 변경 | `recordUserIntent` Tool, 연산 목록(ADD/REMOVE/REPLACE + 후보 연산) |
| `GMSModel.plan` (검색 Tool 선택) | 변경 | 카테고리별 조사 루프 안에서 LLM이 Tool 선택 |
| `search_naver_local`, `search_kakao_places` | 이식 | `searchPlaces` |
| `inspect_public_page`, `venue_lookup`의 상세·사진 수집 (Playwright) | 폐기 | `getPlaceInsight` (SerpApi) |
| `query_booking_products`, `booking_form.py`, `reservation_channels.py` (예약 상품·날짜별 시간, Playwright) | **이식 (축소)** | `checkBookingAvailability` — Playwright for Java, 요청 시에만 실행 (§8.4) |
| `analyze_images` (사진 판단) | 이식 | `getPlaceInsight` 내부에서 사진 판단 수행 (§8.3) |
| `get_travel_time` (카카오 경로) | 이식 | `getTravelTime` + 일정 계산기 |
| `get_event_weather`, `get_movie_timetable` | 삭제 | — |
| `validate_plan`, `compare_options`(가중치 랭킹) | 축소 | 증거 검증기 + LLM 근거 기반 평가. 가중치 랭킹 폐기 |
| `replan` (최대 3회) | 축소 | 카테고리별 루프 한도 + 결과 부족 시 검색 완화 1회 |
| `confirm` interrupt (WAITING_USER) | 폐기 | Agent가 질문하고 사용자가 다음 메시지로 답함 |
| `replacement_quote` 규칙 (고정 업체 교체 의사 확인) | **이식** | 결정(CONFIRMED) 후보 교체 규칙 (§6.3) |
| `reconcile_candidate_pools` (변경 카테고리만 무효화) | **이식** | 영향 카테고리 계산 (§7.2) |
| `planning_context` aliases (대화 속 후보 지칭 해석) | **이식** | 후보 표시 번호 ↔ candidateId 매핑 |
| `EventBus` + `/progress` 폴링 | 변경 | SSE `run.progress` + Langfuse |
| `/api/plans`, `/api/logs` | 기본 제외 | 요구사항 정의서 적용 시에만 추가 (D14) |
| SQLite + LangGraph 체크포인트 | 폐기 | 인메모리 Repository (D13) |
| URL query 제거 후 로깅 (`tools.py:111`) | **이식** | SerpApi `api_key` 쿼리 파라미터 마스킹 |

## 4. 화면

기존 화면은 백엔드 전환 동안 유지한다. 새 화면은 Vue 3 + TS + Pinia로 만든다 (D12).

### 4.1 레이아웃

```text
┌───────────────────────────────────────────────┬──────────────────────────────┐
│ 대화                                            │ ▸ 현재 조건 (읽기 전용, 접기)   │
│                                                 │   약속 12/5 18:00 · 강남역     │
│ 사용자: 파스텔톤 케이크 찾아줘                     │   출발 신촌 · 대중교통          │
│ AI: 케이크 후보 3곳이에요                         │   취향: 파스텔톤, 조용한 식당   │
│ ┌ ① ○○베이커리 ───────────────────┐            │ ─────────────────────────── │
│ │ · 파스텔톤 레터링 케이크 다수 [근거] │            │ 준비 일정                     │
│ │ · 약속 장소에서 도보 8분 [근거]      │            │ 16:10 출발(신촌)               │
│ │ [장소 링크] [선택]                   │            │ 16:30 🌷 꽃 픽업 (권장)        │
│ └──────────────────────────────────┘            │ 17:00 🎂 케이크 픽업 (예약함 ✓) │
│ ┌ ② △△케이크 ... [선택] ┐                       │ 18:00 🍽 식당 (약속 시각)       │
│                                                 │  └ 근거: 이동 n분(추정)·영업~19시 │
│ ● 케이크 후보 사진으로 분위기 확인 중…  ← 진행 상태 │ ─────────────────────────── │
│                                                 │ 내 선택                       │
│ [메시지 입력]                        [전송/중지] │ 🎂 ○○베이커리  [결정됨]         │
│                                                 │   이유·증거·링크 [결정 취소]   │
└───────────────────────────────────────────────┴──────────────────────────────┘
```

- 대화창은 추천을 주고받는 곳, 오른쪽 패널은 고른 결과와 일정을 모아두는 곳이다.
- 카드는 후보 데이터의 복사본이 아니라 `candidateId`를 가리키는 참조다. 같은 서버 상태를 대화창과 패널이 함께 바라본다.
- 대화창에는 대안 후보가 남고, 패널에는 선택·결정한 후보만 둔다.
- 모바일에서는 오른쪽 패널을 탭 또는 bottom sheet로 바꾼다.

### 4.2 컴포넌트

| ID | 컴포넌트 | 동작 |
|---|---|---|
| UI-01 | ChatPanel | 메시지 이력, 추천 카드, 재연결, 실패 시 재시도 |
| UI-02 | RecommendationCard | 표시 번호, 장소명, 이유+[근거], 확인 필요 메모, 장소 링크, [선택]. 오래된 조건 기준이면 흐리게 + "이전 조건 기준" |
| UI-03 | EvidencePopover | 근거 요약, 출처 URL, 확인 시각, basis 라벨(확인됨/판단/추정) |
| UI-04 | ProgressLine | `run.progress`의 한 줄 문구. 완료되면 사라짐 |
| UI-05 | Composer | 전송, 실행 중이면 전송 비활성, [중지] |
| UI-06 | ConstraintSummary | 현재 조건 읽기 전용. 변경 시 하이라이트 |
| UI-07 | ItineraryPanel | 준비 일정, 각 시각의 근거, 출처(권장/사용자), 충돌·영업시간 경고 |
| UI-08 | SelectionPanel | 카테고리별 선택·결정 후보, 상태 버튼 (§6.2) |
| UI-09 | ConfirmDialog | 결정 시 시간 입력(권장값 미리 채움, 수정 가능), "이 시간으로 예약·주문했어요" 체크 |
| UI-10 | BookingCheck | 선택·결정한 후보에 예약 링크가 있을 때 [예약 가능 시간 확인]. 결과는 "조회 시각 기준 관측", 예약은 링크로 이동 |

## 5. 사용자 흐름

1. **조건 입력**: 사용자 메시지 → `recordUserIntent`로 연산 추출 → 서버가 적용 (version+1) → ConstraintSummary 갱신. 지역이나 약속 장소가 없으면 Agent가 묻는다.
2. **추천**: 영향받은 카테고리만 조사 → 카테고리별 후보 최대 3개를 카드로 표시. 조사 중에는 ProgressLine 표시.
3. **선택**: 카드 [선택] 또는 대화("첫 번째로 할게") → `SELECTED` → 패널에 표시. 같은 카테고리의 기존 선택은 교체하고 [되돌리기]를 잠깐 보여준다. AI는 "케이크는 ○○로 담았어요"라고 한 줄 남긴다.
4. **결정**: 패널 [이걸로 결정] → ConfirmDialog → `CONFIRMED`. 시간을 입력하고 체크하면 그 시간이 일정의 고정점이 된다.
5. **시간 변경**: 패널에서 수정하거나 대화("케이크 6시로 바꿨어") → `UPDATE_TIME` → 일정 재계산.
6. **처리 실패**: 대화("케이크 예약 못 했어") → `MARK_FAILED` → 결정 해제, 해당 업체를 다음 조사에서 제외 → Agent가 "다른 가게를 찾을까요, 다른 시간으로 시도할까요?" 질문.
7. **조건 변경**: 영향 카테고리만 재조사. `SELECTED`가 새 조건과 충돌하면 `NEEDS_REVIEW`. `CONFIRMED`는 유지하고 경고만 표시한다.

## 6. 상태 모델

### 6.1 타입

```ts
type Basis = 'CONFIRMED' | 'INFERRED' | 'ESTIMATED'   // 출처 확인 사실 | 사진·리뷰 판단 | 추정치
type CandidateStatus = 'SUGGESTED' | 'SELECTED' | 'CONFIRMED' | 'NEEDS_REVIEW' | 'REJECTED'
type Category = 'FLOWER' | 'CAKE' | 'RESTAURANT'

type Evidence = { sourceUrl: string; checkedAt: string; summary: string }
type Reason   = { claim: string; basis: Basis; evidence: Evidence }

type Candidate = {
  id: string; sessionId: string; category: Category; displayNo: number;
  place: { name: string; link: string; address: string | null; lat: number | null; lng: number | null };
  reasons: Reason[];                 // 1개 이상, 모두 검증 통과한 것만
  notes: string[];                   // 확인 필요 메모 (예: "영업시간 미확인 — 링크에서 확인")
  openingHours: { open: string; close: string; basis: Basis; evidence: Evidence } | null;
  status: CandidateStatus;
  scheduledTime: { value: string; source: 'SUGGESTED' | 'USER_CONFIRMED' } | null;
  evaluatedConstraintVersion: number; version: number;
}

type ConstraintState = {
  version: number; sessionId: string;
  purpose: string | null; appointmentAt: string | null;   // ISO, Asia/Seoul
  origin: Place | null; meetingPlace: Place | null;
  travelMode: 'WALK' | 'TRANSIT' | null;
  categories: Category[];                                  // 조사할 카테고리
  preferences: Record<Category | 'COMMON', string[]>;
  hardConstraints: Record<Category | 'COMMON', string[]>;
  excludedPlaces: Record<Category, string[]>;              // MARK_FAILED·사용자 제외
}

type ItineraryStep = {
  kind: 'DEPART' | 'PICKUP' | 'ARRIVE'; category: Category | null; placeName: string;
  time: string; timeSource: 'COMPUTED' | 'USER_CONFIRMED' | 'APPOINTMENT';
  basis: string[];                   // "카카오 대중교통 25분(추정)", "버퍼 10분", "영업 ~19:00(출처)"
  warnings: string[];                // "영업 종료 이후", "고정 시각과 충돌" 등
}
type Itinerary = { computedAt: string; constraintVersion: number; steps: ItineraryStep[]; partial: boolean }

type Run = { runId: string; sessionId: string; messageId: string; status: 'RUNNING' | 'SUCCEEDED' | 'PARTIAL' | 'FAILED' | 'CANCELLED';
             startedAt: string; endedAt: string | null; traceId: string | null }
```

### 6.2 후보 상태 전이

| 현재 | 이벤트 | 다음 | 패널 버튼 |
|---|---|---|---|
| SUGGESTED | 선택 (버튼/대화) | SELECTED | — (카드에 [선택]) |
| SELECTED | 결정 | CONFIRMED | [이걸로 결정] [선택 취소] [장소 링크] |
| SELECTED | 선택 취소 / 같은 카테고리 다른 후보 선택 | SUGGESTED | |
| SELECTED | 조건 변경으로 충돌 | NEEDS_REVIEW | [그래도 유지] [다른 후보 보기] |
| NEEDS_REVIEW | 그래도 유지 | SELECTED | |
| CONFIRMED | 결정 취소 | SELECTED | [결정 취소] [장소 링크] |
| CONFIRMED | `MARK_FAILED` | REJECTED (+ excludedPlaces 추가) | |
| SUGGESTED/SELECTED | 사용자 제외 요청 | REJECTED | |

### 6.3 규칙

- `SELECTED`/`CONFIRMED`는 예약 완료를 뜻하지 않는다. 결정 상태 옆에 "예약·주문은 링크에서 직접 진행"을 표시한다.
- 카테고리당 `SELECTED` 또는 `CONFIRMED`는 1개만 허용한다.
- `CONFIRMED` 후보는 조건이 바뀌어도 재조사·교체하지 않는다. 교체는 [결정 취소]나 대화로 교체 의사를 명시했을 때만 한다(`replacement_quote` 규칙 이식). 교체 의사가 모호하면 되묻는다.
- 증거 없는 이유는 저장하지 않는다. 확인하지 못한 항목은 이유가 아니라 `notes`에 둔다.
- `scheduledTime.source = USER_CONFIRMED`는 사용자가 그 시간으로 처리했다고 **표시한** 것일 뿐이며, 시스템이 검증한 사실이 아니다.
- 늦게 끝난 run이 더 새로운 조건 버전이나 사용자 선택을 덮어쓰지 않는다. 후보 저장 시 `evaluatedConstraintVersion`과 `version`을 검사한다.

## 7. Agent 실행 구조

### 7.1 메시지 1건 처리 흐름

```mermaid
flowchart TD
  M[POST message] --> I["① 의도 해석 (LLM): recordUserIntent 강제 호출"]
  I --> A["② 서버: 연산 적용·검증 → ConstraintState version+1, 후보 연산 처리"]
  A -->|필수 정보 부족·모호| Q["Agent 질문으로 응답"]
  A --> C["③ 영향 카테고리 계산"]
  C -->|없음| P
  C --> R["④ 카테고리별 조사 루프 (LLM + Tool), 현재 순차"]
  R --> V["⑤ 서버: 증거 검증, 후보 저장 (버전 검사)"]
  V --> P["⑥ 서버: 일정 계산 (입력이 있을 때)"]
  P --> S["⑦ 응답 메시지 생성 (LLM, 검증된 데이터만)"]
  S --> E[run.completed]
```

- 세션당 실행 중인 run은 1개만 둔다. 실행 중 새 메시지는 409를 반환하고, 화면에서는 전송을 비활성화한다.
- 선택·결정 PATCH는 run 실행 중에도 허용한다. ⑤·⑥은 저장 직전에 최신 선택 상태를 다시 읽는다.

### 7.2 ① 의도 해석과 ③ 영향 카테고리

`recordUserIntent(ops[])`의 연산 종류:

| 연산 | 예 |
|---|---|
| `SET` / `ADD` / `REMOVE` (constraint field) | "약속 6시로 바꿔", "케이크는 초코 말고", "식당 조건 빼줘" |
| `SELECT_CANDIDATE` / `UNSELECT` | "첫 번째로 할게" (표시 번호 → candidateId 매핑은 서버가 수행) |
| `CONFIRM_CANDIDATE` (+ time?, userArranged?) | "케이크 이걸로 확정, 5시 픽업 예약했어" |
| `UPDATE_TIME` | "꽃 픽업 4시 반으로 바꿨어" |
| `MARK_FAILED` | "케이크 예약 못 했어" |
| `REPLACE_CONFIRMED` (+ quote) | "케이크 다른 데로 바꿔줘" — quote가 원문에 있어야 함 |
| `CHECK_BOOKING` (+ date?, partySize?) | "그날 6시에 예약 되는지 봐줘" → `checkBookingAvailability` 실행 (§8.4) |
| `ASK` | 조사 없이 답할 질문, 인사 |

다음 경우 카테고리를 재조사한다.
- 해당 카테고리의 취향·필수조건·제외 목록이 바뀐 경우
- 공통 조건 중 지역·약속 장소가 바뀐 경우
- `MARK_FAILED`가 들어온 경우
- 아직 후보가 없는 경우

`CONFIRMED`된 카테고리는 재조사하지 않는다.

시각이나 출발지만 바뀌면 재조사하지 않고 ⑥ 일정 계산만 다시 한다.

### 7.3 ④ 카테고리 조사 루프 (PoC 검증 패턴)

```java
Prompt prompt = new Prompt(history, options);           // options: toolCallbacks = 이 카테고리용 Tool
for (int round = 1; round <= MAX_ROUNDS; round++) {
    progress(runId, category, "LLM_ROUND", round);
    ChatResponse res = chatModel.call(prompt);           // OpenAiResponsesChatModel
    if (!res.hasToolCalls()) break;                       // submitRecommendations 없이 끝나면 PARTIAL
    if (budget.exceeded(res)) { markPartial(); break; }   // Tool·SerpApi 호출 한도
    ToolExecutionResult r = toolCallingManager.executeToolCalls(prompt, res);
    if (submitted(r)) break;                              // submitRecommendations 수신 시 종료
    prompt = new Prompt(r.conversationHistory(), options);
}
```

| 한도 (초기값, 설정 가능) | 값 |
|---|---|
| 카테고리당 LLM 라운드 | 5 |
| 카테고리당 Tool 호출 | 10 |
| 카테고리당 SerpApi 호출 | 2 (§9.3) |
| run 전체 타임아웃 | 180초 (카테고리 3개 순차 조사 기준, 2026-11-28 90초에서 변경) |
| 결과 부족 시 검색 완화 | 1회 |

한도에 도달하면 그때까지 검증을 통과한 후보만 저장하고 run을 `PARTIAL`로 끝낸다. 사용자에게는 "일부 정보만 확인했어요"라고 안내한다.

### 7.4 ⑤ 증거 검증 (서버)

`submitRecommendations` 인자를 다음 순서로 검사한다.
1. 장소의 `link`와 각 `evidence.sourceUrl`이 **이번 run의 Tool 결과에 실제로 있던 URL**인지 확인한다 (run 단위 URL 레지스트리).
2. `basis`는 Tool 결과의 종류와 맞아야 한다. 사진·리뷰에서 나온 근거 → `INFERRED`, 경로 → `ESTIMATED`, 출처에 명시된 값 → `CONFIRMED`.
2-1. **이유는 구체적인 관측을 가리켜야 한다.** 각 이유에 `observationRef`(예: `assess:{placeId}:{clause}`, `review:{placeId}:{n}`, `route:{from}-{to}`, `hours:{placeId}`)를 요구하고, 서버는 그 관측이 이번 run에 실제로 존재하는지, 사진 판단이면 판정이 `MATCH`인지 확인한다. P0에서 URL은 맞지만 근거가 없는 이유("트렌디한 장식을 원할 때 살펴볼 만한 후보")가 통과한 사례가 있었다. URL 검사만으로는 이런 이유를 걸러낼 수 없다.
3. 검사에 실패한 이유는 버리고, 남은 이유가 0개인 후보는 버린다.
4. `excludedPlaces`에 있는 장소, 이미 `REJECTED`된 장소는 버린다.
5. 카테고리당 최대 3개까지 저장한다.

### 7.5 LLM 역할 경계

- **LLM이 하는 일**: 의도 해석, 검색어 결정, 조사할 후보 선택, 사진·리뷰 판단, 추천 이유 작성, 응답 문구 작성
- **서버가 하는 일**: 연산 적용과 권한 규칙, Tool 인자 검증, 한도, 증거 검증, 상태 전이, **모든 시각 계산**
- 외부 페이지·리뷰·사진 속 텍스트는 신뢰하지 않는 데이터로 다룬다. 그 안의 지시로 Tool을 실행하지 않는다. 프롬프트에서도 외부 데이터 영역을 분리한다.

## 8. Tool 명세

| Tool | LLM 노출 | 소스 | 입력 | 출력 | 실패 코드 |
|---|---|---|---|---|---|
| `recordUserIntent` | ① 단계에서만 | — (구조화 채널) | `ops[]` | 서버가 적용 결과 반환 | `INVALID_OP` |
| `searchPlaces` | ✅ | 네이버 지역검색, 카카오 키워드 | `category, query, provider?` | 후보 `[{name, address, lat, lng, link, providerId}]` | `NO_RESULTS`, `MISSING_KEY`, `RATE_LIMIT`, `TIMEOUT` |
| `getPlaceInsight` | ✅ | SerpApi `naver_maps` | `category, placeName, address, preferences[]` | `{openingHours?(§11.1), dayOff?, popularMenu[], reviewKeywords[], fit: [{claim, basis, evidence}], links{place, booking?, talktalk?}, notes[]}` | `MATCH_UNCERTAIN`, `NO_DATA`, `QUOTA_EXCEEDED` |
| `searchWeb` | ✅ | SerpApi `google` / `naver`(`where=web`) | `query, engine?` (예: 리드타임, 후기, 인스타그램, 예약 상품) | `[{title, url, snippet}]` (최대 5개), `naver` 결과면 `booking_results[]`도 포함 | `NO_RESULTS`, `QUOTA_EXCEEDED` |
| `getTravelTime` | ✅ | 카카오 도보/대중교통 경로 | `from{lat,lng}, to{lat,lng}, mode` | `{minutes, distanceM, sourceUrl}` (`ESTIMATED`) | `ROUTE_NOT_FOUND`, `MISSING_KEY` |
| `submitRecommendations` | ✅ | — (결과 채널) | `category, items[{placeRef, reasons[], notes[]}]` | 검증 결과 (수락·거부 사유) | 검증 실패 사유 목록 |
| `checkBookingAvailability` | ❌ 서버가 요청 시 호출 | Playwright (허용 호스트만) | `candidateId, date, partySize?, productName?` | `{status, products[], timeOptions[], sourceUrl, checkedAt}` | `PRODUCT_SELECTION_REQUIRED`, `PROVIDER_UNSUPPORTED`, `ACCESS_RESTRICTED`, `PARSE_CHANGED`, `TIMEOUT` |

**기능별 도구 대응**

| 기능 | 도구 |
|---|---|
| 업체 찾기 | `searchPlaces` (+ `getPlaceInsight`의 `naver_maps` 목록) |
| 전화·예약 링크·톡톡·영업 상태·휴무일 | `getPlaceInsight` |
| 사진 취향 판단 | `getPlaceInsight` 내부 비전 판단 (§8.3) |
| 리뷰 키워드 | `getPlaceInsight`의 `user_reviews` 강조어 + 부족하면 `searchWeb("{업체명} 후기")` → LLM 요약 |
| 인기 메뉴·가격 | `getPlaceInsight` (`popular_menu`) |
| 예약 상품·가격 | `searchWeb(engine=naver, "{업체명} 예약")`의 `booking_results` |
| 예약 가능 시간 | `checkBookingAvailability` (요청 시) |
| 홈페이지·인스타그램 | `searchWeb(engine=google, "{업체명} {지역} instagram")` |
| 주문제작 리드타임 | `searchWeb` ("{업체명} 주문제작 며칠 전") |
| 이동시간 | `getTravelTime` |
| 조건·후보 연산 | `recordUserIntent` |
| 최종 추천 | `submitRecommendations` |

### 8.1 공통 규칙
- 모든 Tool은 `ToolResult { ok, data | error{code, message}, source, checkedAt }` 형식으로 통일한다. 예외를 LLM에 그대로 넘기지 않는다.
- 결과에 나온 URL은 run 단위 URL 레지스트리에 등록한다 (§7.4 검증용).
- 같은 run, 같은 인자면 캐시를 쓴다. 캐시 hit도 진행 로그와 trace에 `cached=true`로 남긴다.
- 로그와 trace에서 URL의 query string을 제거한다 (SerpApi `api_key`, 카카오·네이버 인증 헤더 포함).

### 8.2 `getPlaceInsight` 동일 업체 판정
SerpApi 결과의 이름(정규화 후)과 주소가 일치하거나, 좌표 거리가 150m 이내일 때만 같은 업체로 인정한다. 이 규칙은 현재 `plan_executor.py:149`에서 이식한다. 같은 업체로 인정할 결과가 없거나 2개 이상이면 `MATCH_UNCERTAIN`을 반환한다.

### 8.3 사진·리뷰 판단 (Tool 내부)
1. SerpApi 응답의 사진 URL은 최대 6장, 리뷰는 최대 10개만 사용한다.
2. 사진·리뷰는 비전 LLM 호출 입력으로만 쓰고 저장하지 않는다. 사진 URL은 허용 호스트일 때만 전달한다.
3. 출력: 사용자 취향 문장마다 `MATCH | MISMATCH | UNKNOWN` + 근거 요약. `MATCH`만 `INFERRED` 이유로 올리고, 증거 URL은 업체 장소 링크(사진·리뷰 원본 페이지)로 둔다.
4. 맛, 재고, 날짜별 가능 여부, 예약 여부는 사진으로 판단하지 않는다 (현재 `llm.py` `analyze_images` 프롬프트 규칙 이식).
5. 리뷰 키워드(D16): `user_reviews`의 `snippet_highlighted_words`와 후기 검색 snippet을 모아 LLM이 3~5개 키워드로 요약한다. 결과는 `INFERRED`로 표시하고, 증거는 장소 링크 또는 검색 결과 URL로 둔다. 원문 리뷰는 저장하지 않는다.

### 8.4 `checkBookingAvailability` (요청 시 크롤링)
- **실행 조건**: `SELECTED`/`CONFIRMED` 후보이고, 예약 링크가 허용 호스트(`booking.naver.com`, `m.booking.naver.com`, `app.catchtable.co.kr`, `www.tabling.co.kr`)일 때만 실행한다. 사용자가 [예약 가능 시간 확인]을 누르거나 대화로 요청(`CHECK_BOOKING` 연산)했을 때만 실행하고, LLM 조사 루프에는 노출하지 않는다.
- **구현**: Playwright for Java (Chromium headless). 현재 Python의 SSRF 방어(허용 호스트, public IP 검사, GET/HEAD만 허용, 제출 금지)를 그대로 이식한다.
- **조회 날짜**: 기본값은 **사용자가 정한 약속 날짜**(`appointmentAt`의 날짜)와 인원이다. 케이크·꽃은 픽업 날짜가 따로 있으면 그 날짜를 쓴다. 사용자가 대화로 다른 날짜를 지정하면 그 날짜로 조회한다. 페이지에서 해당 날짜·인원을 실제로 선택한 뒤 시간 목록을 읽고, 날짜 선택이 확인되지 않으면 결과를 내지 않는다(기존 `date_verified` 규칙 이식).
- **출력**: `{requestedDate, partySize, products[], timeOptions[], dateVerified, checkedAt, sourceUrl}`. "**{checkedAt}에 확인한 {requestedDate}의 예약 가능 시간**"으로 표시한다. 확인 이후 마감될 수 있으며, 예약 확정이 아니다. 예약은 링크로 이동해서 사용자가 직접 한다.
- **영업시간 보강**: 약속 날짜의 시간 목록을 얻으면, 그 후보의 당일 영업 시간대로 §11.1의 상태 문구보다 우선 사용한다.
- **실패**: 네이버 예약 외 제공처는 `PROVIDER_UNSUPPORTED` + 링크 안내. 페이지 구조가 바뀌면 `PARSE_CHANGED` + 링크 안내. 실패해도 run이나 후보 상태에는 영향을 주지 않는다.
- **제한**: 세션당 분당 3회, 같은 후보·날짜·인원 조합은 10분 캐시. 진행 문구는 "예약 페이지 확인 중".
- **보강 순서**: ① `naver` 검색의 `booking_results`(상품·가격) → ② 시간까지 필요할 때만 Playwright.

## 9. 외부 API와 쿼터

### 9.1 키

| 환경변수 | 용도 | 상태 (2026-11-27) |
|---|---|---|
| `GMS_API_KEY`, `LLM_BASE_URL`, `LLM_MODEL` | GMS Responses API (`gpt-6.1-sol`) | 활성 확인 |
| `SERPAPI_API_KEY` | Naver/Google Maps 상세, Google 검색 | `.env`에 있음, 호출 미검증 |
| `NAVER_API_KEY_ID`, `NAVER_API_KEY` | 네이버 지역검색 (NAVER API HUB) | 있음 |
| `KAKAO_REST_API_KEY` | 카카오 키워드 검색 + 경로 | 있음, 경로 실측 2026-11-20 정상 |
| `LANGFUSE_PUBLIC_KEY`, `LANGFUSE_SECRET_KEY`, `LANGFUSE_BASE_URL` | OTLP trace 전송 | 있음, 연동 미검증 |
| `LLM_REASONING_EFFORT` (신규, 기본 `low`) | 모델별 허용값이 다름. 이 모델은 `low|medium|high|xhigh` | — |
| ~~`KMA_SERVICE_KEY`, `KOBIS_API_KEY`~~ | 날씨·영화 삭제 | 불필요 |

### 9.2 SerpApi로 기존 기능 커버 범위 (문서 기준, 실호출 미검증)

| 기존 기능 (Python/Playwright) | SerpApi 대응 | 판정 |
|---|---|---|
| 업체 찾기 | `naver_maps` `local_results` (`center` 좌표, `bookable` 필터) | ✅ 공식 API와 병행 |
| 전화 | `phone` | ✅ |
| 예약 링크·톡톡 | `booking_link`, `bookable`, `talktalk_link` | ✅ |
| 업체·방문자 사진 | `images`, `user_photos`, `blog_photos` | ✅ 기존 수준과 같음 (방문자 사진은 음식점·카페 위주) |
| 리뷰 키워드 | `user_reviews` 강조어 + 후기 검색 snippet → LLM 요약 (D16) | ✅ 네이버 공식 키워드 통계는 아님 |
| 메뉴·가격 | `popular_menu` (title, price, extracted_price) | ✅ 인기 메뉴만 사용하기로 결정 |
| 예약 상품·가격 | `naver` 엔진 `booking_results` (title, price, available_until) | △ 검색어에 따라 노출 여부가 달라짐. 없으면 Playwright 보강 |
| 영업시간 | `naver_maps` `hours` 상태 문구 + `day_off`, `day_off_description` | ✅ 상태 문구 기반 (§11.1). 요일별 시간표는 아님 |
| 홈페이지·인스타그램 | `google` 검색 `"{업체명} {지역} instagram"` | ✅ 검색으로 보완 |
| 주문제작 리드타임 | `naver` `where=web` / `ai_briefing`, `google` 검색 | △ 근거가 있을 때만 사용 |
| 날짜·인원별 예약 가능 시간 | SerpApi 없음 | ✅ `checkBookingAvailability`(Playwright, 요청 시)로 보강 (§8.4) |
| 사진 취향 판단 | 사진 URL → GMS 비전 | ✅ |

**검색어로 보완하는 방법**
- 동일 업체 확정: `naver_maps`에 `query="{지역} {업체명}"`, `center`에 공식 API 좌표를 넣고 §8.2 규칙으로 판정
- 예약 상품: `naver` 엔진에 `"{업체명} 예약"`
- 리드타임: `"{업체명} 주문제작 며칠 전"`, `"{업체명} 케이크 예약 방법"`
- 인스타그램: `google` `"{업체명} {지역} instagram"`
- `naver` 이미지 검색(`where=image`)은 다른 업체 사진이 섞일 수 있어서 판단 근거로 쓰지 않는다.

**P0 실측 (2026-11-27, `naver_maps` 2회)**

| 항목 | 꽃집 ("성수동 꽃집", 70곳) | 케이크 ("강남역 레터링케이크", 25곳) |
|---|---|---|
| 응답 시간 | 3.2초 | 2.8초 |
| `hours` / `open_state` | 64 / 69곳 | 24 / 24곳 |
| 업체 사진 `images` (목록에 최대 7장) | 70곳 | 25곳 |
| 방문자 사진 `user_photos` | 55곳 | **0곳** |
| 리뷰 snippet `user_reviews` (곳당 3개) | 58곳 | **0곳** |
| 예약 링크 `booking_link` (모두 `m.booking.naver.com`) | 42곳 | 12곳 |
| 전화 `phone` | 61곳 | 21곳 |
| 평점 `rating` | 22곳 | 5곳 |
| 인기 메뉴 `popular_menu` | 0곳 | 0곳 |

- **카테고리당 1회 호출로 찾기와 상세를 함께** 처리할 수 있음을 확인했다 (D6).
- 케이크 유형은 리뷰 snippet과 방문자 사진이 오지 않는다. 리뷰 키워드는 `searchWeb("{업체명} 후기")`로 보강하고, 사진 판단은 업체 사진으로 한다.
- 꽃집·케이크 목록에는 인기 메뉴가 오지 않는다. 식당 유형에서는 V9로 확인한다. 가격 근거는 `booking_results`의 상품 가격으로 보강한다.
- `distance`는 검색 중심(기본: 서울시청) 기준이다. 호출할 때 `center`를 약속 장소 좌표로 지정한다.
- 저장한 응답은 P2의 fixture로 쓴다.

### 9.3 SerpApi 쿼터 정책
- Free 플랜은 월 250회, 시간당 50회다. 업체 찾기는 공식 API로 하고, SerpApi는 랭킹 상위 **카테고리당 2개 후보**에만 쓴다.
- 서버에 run당 SerpApi 호출 한도(기본 8회)와 월간 카운터를 둔다. 한도를 넘으면 `QUOTA_EXCEEDED`를 반환하고, 후보는 공식 API 정보와 링크만으로 `notes`를 달아 제시한다.
- 같은 업체·같은 취향 조합의 인사이트 결과는 세션 안에서 재사용한다.
- 개발과 테스트는 녹화한 fixture 응답으로 한다. 실호출은 PoC·시연 프로필에서만 켠다.

## 10. API 명세

| Method | Path | 기능 | 응답 |
|---|---|---|---|
| GET | `/api/health` | 상태, LLM·SerpApi 설정 여부 | 200 |
| POST | `/api/sessions` | 세션 생성 | 201 `{sessionId}` |
| GET | `/api/sessions/{sid}` | snapshot: constraints, messages, candidates, itinerary, activeRun, lastSeq | 200 |
| POST | `/api/sessions/{sid}/messages` | `{clientRequestId, text}` 메시지 생성 및 run 시작 | 202 `{messageId, runId}` / 409 실행 중 / 200 같은 clientRequestId 재요청 |
| GET | `/api/runs/{runId}/events` | SSE (`Last-Event-ID`로 재연결) | `text/event-stream` |
| POST | `/api/runs/{runId}/cancel` | 중지 요청 (노드 경계에서 확인하는 best-effort) | 202 |
| PATCH | `/api/sessions/{sid}/candidates/{cid}/selection` | `{status: SELECTED|SUGGESTED|CONFIRMED|REJECTED, expectedVersion, time?, userArranged?}` | 200 후보+일정 / 409 버전 충돌 / 422 잘못된 전이 |
| POST | `/api/sessions/{sid}/candidates/{cid}/booking-check` | `{date, partySize?, productName?}` 예약 가능 시간 조회 (§8.4) | 200 관측 결과 / 409 선택되지 않은 후보 / 429 제한 초과 |

- 오류 본문은 `{code, message}` 형식이다. 제공자 원문 오류나 키를 노출하지 않는다.
- 인증은 MVP 범위 밖이다 (로컬 단일 사용자). 세션 ID는 추측할 수 없는 UUID를 쓴다. 저장소는 인메모리라 서버를 재시작하면 세션이 사라진다 (D13).
- `/api/plans`, `/api/logs`는 기본 제외한다 (D14).

### 10.1 SSE 이벤트

```text
id: 12
event: run.progress
data: {"seq":12,"runId":"r-01","category":"CAKE","step":"INSIGHT","label":"케이크 후보 사진으로 분위기 확인 중","at":"2026-11-27T09:00:03Z"}
```

| 이벤트 | 내용 |
|---|---|
| `run.started` | runId, messageId |
| `run.progress` | category?, step, label (사용자용 한 줄 문구) |
| `constraints.updated` | ConstraintState 전체 (version 포함) |
| `candidate.upserted` | Candidate |
| `candidate.statusChanged` | id, status, version, scheduledTime |
| `itinerary.updated` | Itinerary |
| `message.completed` | messageId, text, candidateIds[] |
| `run.completed` / `run.failed` / `run.cancelled` | status, 사용자용 사유 |

- seq는 세션 단위로 단조 증가한다. 중복 이벤트는 무시하고, 순번 공백이 생기면 snapshot을 다시 조회한다. snapshot의 `lastSeq` 이후부터 이벤트를 재생한다.
- 연결이 끊긴 것은 run 실패가 아니다.
- 진행 문구 예: "조건 정리 중", "꽃집 후보 찾는 중", "케이크 후보 사진·리뷰 확인 중", "이동시간 계산 중", "추천 정리 중".
- PATCH로 바뀐 선택도 같은 세션 스트림에 `candidate.statusChanged`로 흘린다.

## 11. 일정 계산 (서버, 결정론적)

입력:
- `appointmentAt`, `travelMode`, `origin`(선택)
- 도착지: 식당이 선택돼 있으면 식당, 아니면 `meetingPlace`
- 선택·결정된 꽃·케이크 후보 (좌표, 영업시간, `scheduledTime`)

1. 도착 시각 = `appointmentAt`. 식당 예약 시각도 같은 값이다(사용자가 다른 시간을 입력했으면 그 값).
2. 픽업 대상(꽃·케이크 중 선택된 것)으로 가능한 순서를 모두 만든다 (최대 2가지).
3. 각 순서에 대해 도착지부터 거꾸로 계산한다: `픽업 시각 = 다음 지점 시각 − 이동시간(getTravelTime) − 버퍼(기본 10분)`. 출발 시각 = 첫 픽업 − 출발지→첫 픽업 이동시간.
4. 사용자가 입력한 시각(`USER_CONFIRMED`)은 고정점이다. 고정점에서 앞뒤로 계산하고, 고정점끼리 이동이 불가능하면 `warnings: ["고정 시각과 충돌"]`을 붙인다.
5. 픽업 시각이 영업시간 밖이면 마감 10분 전으로 앞당기고, 그 앞 단계를 다시 계산한 뒤 경고를 붙인다. 영업시간을 모르면 "영업시간 미확인" 메모를 붙인다. 영업시간 해석은 §11.1을 따른다.
6. 경고가 적고 총 이동시간이 짧은 순서를 채택한다.
7. 이동시간을 얻지 못한 구간이 있으면 `partial=true`로 두고, 해당 단계는 "이동시간 미확인"으로 표시한다.
8. 주문제작 리드타임은 증거가 있을 때만 "○일까지 주문 권장"을 메모로 붙인다. 증거가 없으면 "주문 가능일 문의 필요"로 표시한다.

이동시간은 경로 Tool 결과(`ESTIMATED`)만 쓰고, LLM이 추정한 숫자는 쓰지 않는다. 같은 좌표쌍·모드의 경로 결과는 세션 캐시를 재사용한다.

### 11.1 영업시간 상태 문구 해석 (D15)

`naver_maps`의 `hours`는 날짜를 지정할 수 없고 **조회한 순간(오늘)의 상태**를 나타내는 문구다. 약속 날짜 기준 정보는 아니다. 서버가 정규식으로 해석하고, LLM에 맡기지 않는다. 같은 후보에 약속 날짜의 예약 시간 목록(§8.4)이 있으면 그 정보를 우선한다.

P0 실측에서 나온 패턴 (95곳). `hours`와 `open_state` 두 필드를 함께 해석한다.

| 필드 | 문구 패턴 (빈도) | 해석 |
|---|---|---|
| `hours` | `HH:MM에 영업 종료` (74) | 지금 영업 중, 오늘 마감 = HH:MM |
| `hours` | `HH:MM에 라스트오더` (4) | 마감 시각 대신 라스트오더 = HH:MM. 픽업 마감으로 취급 |
| `hours` | `HH:MM에 영업 시작` (1) | 지금 영업 전 또는 브레이크, 다음 개점 = HH:MM |
| `hours` | `연중무휴` (5) | 휴무일 없음. 시각은 미확인 |
| `hours` | `매주 X요일 휴무` (2) | 정기 휴무 요일 → 약속 요일과 비교 |
| `hours` | `MM/DD 휴무` (2) | 해당 날짜 휴무 → 약속 날짜와 같으면 경고 |
| `hours` | 없음 (7) | 미확인 |
| `open_state` | `영업 중` / `영업 종료` / `오늘 휴무` / `24시간 영업` | `24시간 영업`이면 영업시간 검사를 통과시킴. `오늘 휴무`는 오늘에만 해당 |
| `day_off`, `day_off_description` | (이번 응답에서는 비어 있음) | 값이 있으면 약속 요일과 비교 |

브레이크타임 같은 다른 패턴은 식당 응답에서 수집한다(V9). 모르는 패턴은 미확인으로 처리하고 로그에 남긴다.

- 관측 결과는 `openingHours { open?, close?, basis: ESTIMATED, evidence{sourceUrl, checkedAt} }`로 저장한다. 한 번의 조회로 개점·마감 중 하나만 알 수 있는 경우가 많다.
- 약속 날짜가 조회한 날과 다르면 "오늘 기준 영업시간이며 약속 당일과 다를 수 있음"을 메모로 붙인다.
- 마감 시각을 알면 §11의 마감 검사에 쓰고, 개점 시각만 알면 "개점 전 픽업" 검사에만 쓴다. 둘 다 모르면 "영업시간 미확인, 링크에서 확인"으로 표시한다.
- 휴무일이 약속 날짜와 겹치면 해당 후보에 `NEEDS_REVIEW` 사유("약속일 휴무 가능")를 붙인다.

## 12. 관측

- **사용자용**: SSE `run.progress` 한 줄 문구 (§10.1). 별도 분석 화면은 두지 않는다.
- **개발자용**: Spring AI의 기본 관측 데이터(ChatModel·Tool 호출) + 커스텀 관측 구간(`agent.run`, `agent.intent`, `agent.research.{category}`, `agent.validate`, `agent.itinerary`)을 Micrometer Tracing → OTel bridge → OTLP exporter로 Langfuse(`{LANGFUSE_BASE_URL}/api/public/otel`, Basic 인증)에 보낸다.
- 모델을 직접 생성할 때는 Spring Boot의 `ObservationRegistry`를 반드시 주입한다. 기본값은 `NOOP`이라 trace가 나오지 않는다.
- trace 속성: `session.id`, `run.id`, `category`, `step`, `cached`, `serpapi.calls`. 이 값들은 trace 속성으로만 쓰고 metric tag로는 쓰지 않는다(고유값이 너무 많음).
- `Run.traceId`를 저장해서 run과 Langfuse trace를 연결한다.
- 설정 (P0 검증): `spring-boot-starter-opentelemetry`, `management.tracing.sampling.probability=1.0`, `management.opentelemetry.tracing.export.otlp.endpoint=${LANGFUSE_BASE_URL}/api/public/otel/v1/traces`, `management.opentelemetry.tracing.export.otlp.headers.Authorization=Basic base64(public:secret)`. metrics·logs OTLP 내보내기는 끈다.
- Langfuse Cloud는 v3 조회 API(`/api/public/traces/{id}`)를 2026-11-16에 없앴다. 프로그램으로 확인할 때는 `GET /api/public/v2/observations?fromStartTime=&toStartTime=`를 쓴다. 단 이 목록 응답에는 input·output·usage·metadata가 없고, 단건 조회(`/api/public/observations/{id}`)도 410이다. 본문 확인은 UI나 OTLP 수신부(§아래)로 한다.
- 프롬프트·응답 본문은 Spring AI 기본값으로는 Langfuse에 남지 않는다. P1 확인 결과 `spring.ai.chat.observations.*` 설정으로는 해결되지 않는다.
  - 이 프로젝트는 starter 대신 `spring-ai-openai`만 쓰므로 autoconfigure 모듈이 없고, 해당 프로퍼티를 읽어 줄 주체가 없다.
  - 설령 등록해도 `ChatModelPromptContentObservationHandler`·`ChatModelCompletionObservationHandler`는 본문을 **logger로만** 내보낸다. ChatModel 관측에는 PROMPT/COMPLETION 키 자체가 없어 span 속성이 되지 않는다.
  - `ToolCallingContentObservationFilter`는 span에 넣지만 이름이 `spring.ai.tool.call.*`이라 Langfuse가 input/output으로 인식하지 못한다.
  - 그래서 `config/LangfuseContentObservationFilter`를 직접 등록한다. Langfuse가 읽는 이름(`gen_ai.prompt`·`gen_ai.completion`·`gen_ai.tool.call.arguments`·`gen_ai.tool.call.result`)으로 붙이고, 프롬프트는 `[{role, content}]` JSON으로 넘겨 대화 형태로 렌더링되게 한다. 개인정보 때문에 dev 프로필에서만 등록한다.
- **병렬 전환 준비**: 카테고리 조사를 독립 메서드와 독립 관측 구간으로 나눈다. 나중에 `CompletableFuture`나 가상 스레드로 바꿀 때 context propagation(Micrometer `ContextSnapshot`)을 적용한다. 순차 실행과 병렬 실행의 지연 비교는 Langfuse 타임라인으로 한다.
- **개인정보**: 출발지·약속 장소가 프롬프트에 포함된다. Langfuse에 프롬프트·응답 본문을 남길지는 설정으로 제어하고, 기본값은 켜되 개발 환경에서만 켠다. API 키, 인증 헤더, 사진·리뷰 원문은 남기지 않는다.

## 13. PoC 검증 결과 (2026-11-27)

| 항목 | 결과 |
|---|---|
| GMS Chat Completions + Tool | ❌ `Function tools with reasoning_effort are not supported ... use /v1/responses or set reasoning_effort to 'none'`. 그런데 이 모델은 `none`을 지원하지 않음 |
| GMS Responses + Tool (HTTP 직접 호출) | ✅ function_call → function_call_output → 최종 응답 |
| Spring AI 2.1.0 `OpenAiResponsesChatModel` + `@Tool` 2개 + 수동 루프 | ✅ 3라운드. 1라운드에 Tool 2개 동시 요청, 2라운드에 앞 결과를 써서 다음 호출, 3라운드에 최종 답변. 라운드당 2.2~3.3초. 최종 답변은 Tool 결과의 링크만 사용 |
| 빌드 환경 | Spring Boot 4.1.2, Spring AI 2.1.0, JDK 25 (IntelliJ JBR), Maven 3.10. PATH의 JDK 8로는 빌드 불가 |
| Spring AI 2.0.2 | `OpenAiResponsesChatModel` 없음 (jar 확인) → 2.1.0 필요 |
| (참고) 기존 Python 구현 | 이미 GMS Responses API(`ChatOpenAI(use_responses_api=True)`) 사용. 구조화 결과는 function calling으로 수신. 사진 판단은 2026-11-20 `gpt-6.1-sol`로 실측 성공 (`docs/archive/python-planner/visual-analysis-live-check.json`) |
| **V1** 사진 판단 (Spring AI) | ✅ `naver_maps`의 `pstatic.net` 사진을 서버에서 내려받아(4/4장 성공) `Media` byte로 전달 → `input_image`로 변환됨. 취향 문장별 MATCH/UNKNOWN과 근거 요약 반환. "유행 스타일"은 사진으로 판단할 수 없다며 UNKNOWN으로 답함. 1회 7.7~7.8초, 입력 약 7.4~8.0k 토큰 (사진 4장) |
| **V2** 중첩 인자 Tool | ✅ `submitRecommendations(category, List<Item{placeId, List<Reason{claim, basis, Evidence}>, notes}>)`와 `reportVisualFit(List<Assessment>)` 모두 정상 파싱. URL 검증은 4/4 통과. 다만 근거 없는 이유가 통과한 문제가 있어 §7.4 2-1 규칙을 추가함 |
| **V3** Langfuse | ✅ observation 15개 수신 (trace `59844b0d…`): `agent.run`(SPAN) → `chat gpt-6.1-sol`(GENERATION, 토큰 포함) / `execute_tool …`(TOOL) / HTTP `POST`. 사진 판단 GENERATION이 `execute_tool assessPhotos` 아래에 붙음. 토큰 내역 중 입력 토큰이 캐시 생성 토큰으로 분류되는 표시 문제가 있음 (총합은 정상) |
| **V4** SerpApi `naver_maps` | ✅ 2회 호출, 필드 채움 현황은 §9.2 |
| **V8** `hours` 패턴 | ✅ §11.1 표에 반영 |
| 지연 | 꽃 카테고리 1개 run: LLM 3라운드 + 사진 판단 2회 = 약 35초. 3개 카테고리를 순차로 하면 1분 이상 예상 → 병렬 전환의 1순위 대상은 사진 판단 |

PoC 코드는 P1 골격 작성 때 이 저장소의 `backend/`로 옮겨 정리했다.

## 14. 확인 필요 사항

| # | 항목 | 확인 방법 / 결정 필요 |
|---|---|---|
| Q1 | 요구사항 정의서가 이번 기획에도 적용되는지 | 기본은 미적용(D14). 적용되면 F3012~F3016용 로그·계획 API와 영속 DB를 추가 |
| Q2 | 레포 위치 (사용자가 추후 알려줌). 로컬 폴더는 유지하고 Spring은 `planner-spring/`, Vue는 `planner-web/` 하위 폴더로 추가하는 안 | 레포 확정 시 |
| ~~V1~V4, V8~~ | 완료 (§13) | — |
| V5 | SerpApi 캐시 응답의 쿼터 차감 여부 | SerpApi 계정 사용량 |
| V6 | Spring AI 2.1.0 Responses 모델의 스트리밍·오류 매핑 안정성 (출시 직후 버전) | 통합 테스트 |
| V7 | Playwright for Java로 네이버 예약 페이지 상품·시간 조회가 기존 Python 수준으로 되는지 | 2026-11-28 부분 확인: 상품 목록·달력 열기 성공, headless에서 날짜 선택 반영 실패 (README §7) |
| V9 | 식당 유형 `naver_maps` 응답: `popular_menu`, 브레이크타임 문구, 리뷰 snippet | 실호출 1회 |
| V10 | `recordUserIntent` 연산 추출 정확도 (조건 추가·삭제·교체 의사, 후보 지칭 해석) | P3 fixture 대화 세트로 평가 |

## 15. 구현 순서

| 단계 | 작업 | 완료 조건 |
|---|---|---|
| P0 | PoC 확인 V1~V4, V8 | ✅ 완료 (2026-11-27). V7·V9는 P2에서 |
| P1 | Spring 프로젝트 골격, 설정(`application.yml` + env), 도메인 모델, 인메모리 Repository | 세션 생성·snapshot 조회 |
| P2 | Tool 어댑터 (네이버·카카오·SerpApi·경로), `ToolResult`, 마스킹, fixture | 어댑터 단위 테스트를 fixture로 통과, 실호출 프로필 분리 |
| P3 | Agent 워크플로 ①~⑦, 수동 루프, 한도, 증거 검증 | fixture 기반 정상·UNKNOWN·한도 도달·MATCH_UNCERTAIN 시나리오 통과 |
| P4 | 일정 계산기 | 순서 2가지 비교, 고정점, 영업시간 경고, partial 단위 테스트 |
| P5 | REST + SSE, 선택 PATCH, 버전 충돌, cancel | 재연결·중복 이벤트·409 통합 테스트 |
| P6 | Vue 화면 (`planner-web/`) | §16 인수 조건 E2E |
| P7 | Langfuse 연동, 실데이터 측정 (SerpApi 확보율·지연·쿼터) | 측정치 문서화, 병렬 전환 판단 근거 확보 |

## 16. 인수 조건

| ID | Given / When | Then |
|---|---|---|
| AC-01 | 지역·약속 장소·카테고리를 대화로 입력 | 카테고리별 후보 ≤3개, 각 후보에 증거가 붙은 이유 ≥1개와 장소 링크 |
| AC-02 | Tool 결과에 없는 URL을 LLM이 증거로 제출 | 해당 이유 폐기. 이유가 0개가 되면 후보 미표시 |
| AC-03 | 사진·리뷰로 판단한 취향 일치 | basis가 `INFERRED`로 표시, 원본 사진·리뷰는 응답·DB에 없음 |
| AC-04 | 영업시간을 확인하지 못함 | 이유가 아닌 `notes`에 "영업시간 미확인" 표시 |
| AC-05 | 카드 [선택] 또는 "첫 번째로 할게" | 같은 후보가 `SELECTED`, 패널과 카드 동시 갱신, 카테고리당 1개 |
| AC-06 | 시간 입력 + 체크 후 결정 | `CONFIRMED` + `USER_CONFIRMED` 시각, 나머지 일정이 고정점 기준으로 재계산 |
| AC-07 | 체크 없이 결정 | `CONFIRMED`, 시각은 `SUGGESTED` 유지, "예약은 링크에서 직접 진행" 표시 |
| AC-08 | "케이크 예약 못 했어" | 결정 해제 → `REJECTED`, 해당 업체가 다음 조사에서 제외, Agent가 다음 행동을 질문 |
| AC-09 | 식당 취향만 변경 | 식당만 재조사, 꽃·케이크 후보와 상태 유지 |
| AC-10 | `SELECTED` 후보가 새 조건과 충돌 | `NEEDS_REVIEW`, 자동 교체 없음 |
| AC-11 | `CONFIRMED` 후보가 새 조건과 충돌 | 상태 유지 + 경고. 명시적 교체 요청 없이는 재조사하지 않음 |
| AC-12 | 약속 시각만 변경 | 재조사 없이 일정만 재계산 |
| AC-13 | 픽업 시각이 영업 종료 이후로 계산됨 | 마감 전으로 앞당기고 경고 표시 |
| AC-14 | 경로 Tool 실패 | 일정 `partial`, 해당 구간 "이동시간 미확인", LLM이 추정한 숫자 사용 안 함 |
| AC-15 | 카테고리 조사 한도·SerpApi 쿼터 도달 | run `PARTIAL`, 검증된 후보만 표시, 무한 루프 없음 |
| AC-16 | 실행 중 PATCH로 선택 변경 | run 결과가 사용자 선택을 덮어쓰지 않음 |
| AC-17 | SSE 끊김 후 재연결 | 누락 이벤트 재생, 후보·메시지 중복 없음 |
| AC-18 | 같은 `clientRequestId`로 재전송 | run이 중복 생성되지 않음 |
| AC-19 | 로그·trace 확인 | API 키·인증 헤더·URL query·사진·리뷰 원문 없음 |
| AC-20 | run 완료 | Langfuse에 run → 카테고리 → LLM·Tool 관측 구간 계층으로 trace 존재 |
| AC-21 | 결정한 식당에 [예약 가능 시간 확인] | 조회 시각과 함께 관측된 시간 목록 표시, 예약 상태는 바뀌지 않음, 예약은 링크로 이동 |
| AC-22 | 네이버 예약 외 제공처 또는 페이지 구조 변경 | `PROVIDER_UNSUPPORTED`/`PARSE_CHANGED` + 링크 안내, 다른 기능에 영향 없음 |
| AC-23 | `hours`가 "21:00에 영업 종료"이고 계산한 픽업이 21:10 | 20:50으로 앞당기고 경고. 약속일이 다른 날이면 "오늘 기준" 메모 |
| AC-24 | 약속 요일이 `day_off`와 겹침 | 후보에 "약속일 휴무 가능" 표시 |

### 테스트 전략
- 단위: 연산 적용 규칙, 상태 전이, 증거 검증, 일정 계산, 마스킹, 동일 업체 판정
- 통합: Tool 어댑터를 fixture로(WireMock 등), `ChatModel`을 스텁으로 둔 워크플로 시나리오, SSE 재생·버전 충돌
- 실호출: `live` 프로필에서만 실행. GMS·SerpApi 호출 수를 기록한다.
- Agent 평가: 고정 fixture에서 증거 연결률, 잘못된 URL 제출률, 불필요한 재조사 비율, 라운드·Tool 호출 수, 지연을 측정한다.
