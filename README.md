# 기념일 준비 Agent (Spring AI)

대화로 약속 조건(날짜·시각, 약속 장소, 출발지, 취향)을 알려 주면 Agent가 **꽃다발·케이크·식당** 후보를 조사·판단해 **장소 + 추천 이유 + 이유의 근거 링크**만 보여준다. 사용자가 후보를 고르면 서버가 약속 시각에서 거꾸로 **권장 픽업 시각**을 계산한다.

- 스택: Java 21 · Spring Boot 4.1 · **Spring AI 2.1** (GMS `gpt-6.1-sol`, Responses API) · **MyBatis** · **MySQL** · Jackson · Vue 3 + TS
- 외부 데이터: SerpApi(`naver_maps` 장소·사진·리뷰, 웹 검색), 카카오(경로), Langfuse(OTLP trace, 선택)
- 상세 설계: [`docs/event-agent-ui-implementation.md`](docs/event-agent-ui-implementation.md) · 고찰 전문: [`docs/consideration.md`](docs/consideration.md)

![작업 화면](docs/screens/01-workspace.png)

---

## 1. 명세서 요약 (Spring AI 활용 Project, 특화 모듈 12회차)

**목표**: Tool·Service·Prompt의 역할을 구분하고, Spring AI로 단일·다중 Tool 호출 구조를 설계한다. LLM이 추측이 아니라 **Tool 실행 결과를 근거로** 응답하게 하고, **Planner**로 Tool 호출 흐름을 제어한다.

**프로젝트 구조 기준**: 기능 단위가 아니라 **역할 단위 패키지** — `controller`(REST 수신·흐름 제어) · `tool`(LLM이 부르는 기능, 하나의 책임, 로직은 service에 위임) · `service`(외부 API·내부 데이터) · `dao`(MyBatis) · `config`(LLM Client·Prompt·Tool 등록) · `planner`(다중 Tool 호출 순서 관리, 서버 주도 실행).

**필수 라이브러리**: Spring Boot, MyBatis, Spring AI, Jackson-databind / **DB**: MySQL / **언어**: Java 17+

| 번호 | 분류 | 요구사항 | 우선순위 |
|---|---|---|---|
| F1201 | 구조 | Client / Tool / Resource / Prompt 역할 분리 | 필수 |
| F1202 | 연동 | Spring AI 기반 LLM 연동, 벤더 비종속 | 필수 |
| F1203 | Tool | 단일 Tool 호출 (기존 서비스 또는 외부 API) | 필수 |
| F1204 | Tool | 다중 Tool 연쇄 호출 (앞 결과가 다음 입력) | 필수 |
| F1205 | Tool | Tool 결과 기반 AI 응답 생성 | 필수 |
| F1206 | Planner | Tool 호출 순서 관리, 불필요한 호출 방지 | 심화 |
| F1207~F1209 | 고찰 | 단일/다중 비교 · Spring AI 장점·한계 · AI Server 분리 설계 | 심화 |

**제출물**: 소스코드, 기능별 실행·검증 결과, (심화) 고찰 보고서, README(개요·실행 방법·기본/심화 기능 설명). 이 README에 모두 정리했다.

---

## 2. 기능 설명

### 기본 기능 (필수)

| 번호 | 구현 | 위치 |
|---|---|---|
| **F1201** 역할 분리 | **Client** = REST 컨트롤러(세션·메시지·후보 선택·SSE) / **Tool** = `@Tool` 클래스 6개 / **Resource** = 이번 실행의 Tool 결과 저장소 `RunContext` + DB(세션·메시지·후보) / **Prompt** = `resources/prompts/*.st` 템플릿 + `PromptConfig` | `controller/` · `tool/` · `planner/RunContext` · `resources/prompts/` |
| **F1202** Spring AI 연동 | LLM 모델 생성은 `LlmConfig` 한 곳(OpenAI Responses). 나머지 코드는 `ChatModel` · `Prompt` · `ToolCallingChatOptions` · `ToolCallingManager` 인터페이스만 사용 → 모델 교체 시 config만 수정. 테스트는 `ScriptedChatModel`로 교체 | `config/LlmConfig` |
| **F1203** 단일 Tool | 외부 API Tool: `findPlaces`(SerpApi naver_maps) · `searchWeb`(SerpApi 검색) · `travelTime`(카카오 경로) · `assessPhotos`(사진 → 비전 LLM). 단일 호출 구조: `recordUserIntent` — 사용자 메시지를 연산 목록(조건 추가·삭제·후보 선택 등)으로 1회 기록. 각 Tool은 인자 검증·결과 형식만 맡고 로직은 service에 위임 | `tool/` → `service/` |
| **F1204** 다중 Tool 연쇄 | 카테고리 조사: `findPlaces` → (결과의 `placeId`) → `assessPhotos` / `travelTime` / `searchWeb` → (결과의 `ref`) → `submitRecommendations`. 앞 Tool 결과에 없는 placeId·URL은 서버가 거부 | `planner/CategoryResearchPlanner` |
| **F1205** Tool 결과 기반 응답 | 추천 이유마다 Tool 결과의 관측 참조(`observationRef`)를 요구하고 `EvidenceValidator`가 실제 관측 여부를 검사. 근거 URL은 LLM이 아니라 서버가 채움. 최종 응답(`ReplyWriter`)은 검증된 결과만 보고 작성. 시각 계산은 LLM이 아닌 서버 코드(`ItineraryCalculator`) | `planner/EvidenceValidator` · `ReplyWriter` · `service/itinerary/` |

### 심화 기능

| 번호 | 구현 |
|---|---|
| **F1206** Planner | `ConversationPlanner`가 메시지 1건의 순서를 고정: ① 요청 해석 → ② 조건 적용 → ③ 후보 연산(선택·결정·실패) → ④ **조건이 바뀐 카테고리만** 조사 → ⑤ 증거 검증 → ⑥ 일정 계산 → ⑦ 응답. 결정한 카테고리·시각만 바뀐 경우는 재조사하지 않음. **재계획**: 검증을 통과한 후보가 0곳이면 카테고리당 1번 다시 조사(케이크·꽃다발은 출발지 주변, 그 밖에는 범위 확대 + 다른 검색어). 조사 루프 한도: 카테고리당 LLM 5라운드 · Tool 10회, run당 SerpApi 8회, run 180초, 사용자 중지 |
| **F1207** 단일/다중 비교 | 아래 §6 요약, 전문은 `docs/consideration.md` |
| **F1208** Spring AI 장점·한계 | 〃 |
| **F1209** AI Server 분리 설계 | 〃 |

### 서비스 기능 (화면)

- **대화로만 조건 입력·수정** (폼 없음). 왼쪽 패널에 대화로 쌓인 조건이 칩으로 보임
- **후보 카드**: 추천 이유 + 근거 종류(확인됨/판단/추정) + 근거 보기(요약·출처·확인 시각) + 확인 필요 메모 + 네이버 지도 링크
- **선택 → 결정(잠금) → 시간 입력**: 카드 버튼과 대화("2번으로 할게") 모두 같은 서비스로 처리. 결정은 예약이 아니며 예약·주문은 링크에서 직접 진행
- **나의 일정**: 출발 → 픽업 → 약속 장소 도착 타임라인, 영업시간·충돌 경고, 동선 지도(Leaflet)
- **실시간 진행 표시**: SSE로 "케이크 후보 사진 확인 중" 같은 한 줄 진행 문구, 끊겨도 이어받기
- 사용자 계정 없이 세션 단위로 저장(MySQL). 브라우저가 마지막 세션을 기억해 [계속 계획하기]로 이어 봄

---

## 3. 프로젝트 구조

```text
planner-spring/
├── backend/
│   └── src/main/
│       ├── java/com/planner/
│       │   ├── controller/
│       │   ├── planner/
│       │   ├── tool/
│       │   ├── service/
│       │   │   ├── external/
│       │   │   │   ├── naver/
│       │   │   │   └── booking/
│       │   │   └── itinerary/
│       │   ├── dao/
│       │   ├── config/
│       │   ├── domain/
│       │   └── dto/
│       └── resources/
│           ├── prompts/
│           ├── mapper/
│           ├── schema.sql
│           └── application.yml
├── frontend/src/
│   ├── pages/
│   ├── components/
│   ├── stores/
│   └── api/
└── docs/
```

| 패키지 | 역할 (명세의 역할 구분) | 주요 클래스 |
|---|---|---|
| `controller` | REST API 수신, 흐름 시작 (**Client**) | `SessionController` · `MessageController` · `CandidateController` · `EventController`(SSE) |
| `planner` | 다중 Tool 호출 순서 관리 (**Planner**), 실행 결과 저장소 (**Resource**) | `ConversationPlanner`(①~⑦) · `IntentInterpreter` · `CategoryResearchPlanner` · `EvidenceValidator` · `ReplyWriter` · `RunContext` |
| `tool` | LLM이 부르는 기능 단위 (**Tool**), 로직은 service에 위임 | `IntentTool` · `PlaceTool` · `PhotoTool` · `WebSearchTool` · `RouteTool` · `RecommendationTool` |
| `service` | 비즈니스 로직 | 세션 · 선택 · 일정 · SSE 이벤트 |
| `service/external` | 외부 API 연동 | SerpApi · 카카오 · 이미지 다운로드 · `naver/`(장소 파서, 영업시간 해석) · `booking/`(예약 페이지 읽기) |
| `service/itinerary` | 일정 계산 (LLM 미사용) | `ItineraryCalculator` |
| `dao` | MyBatis Mapper | `SessionDao` + `resources/mapper/SessionDao.xml` |
| `config` | LLM Client · Prompt · Tool 실행기 설정 | `LlmConfig` · `PromptConfig` · `AgentConfig` · `PlannerProperties` |
| `resources/prompts` | 프롬프트 원문 (**Prompt**) | `intent` · `research` · `photo-assess` · `reply` |
| `schema.sql` | 테이블 | `planner_session` · `planner_message` · `planner_candidate` |
| `frontend/src` | Vue 3 화면 | `pages`(Home, Workspace) · `components`(대화·후보·일정·지도) · `stores`(SSE 반영) |

### Agent 실행 흐름

```mermaid
flowchart TD
  M[POST 메시지] --> I["① 요청 해석 (LLM)<br/>recordUserIntent 1회"]
  I --> A["② 조건 적용 · ③ 후보 연산 (서버 규칙)"]
  A -->|장소 등 필수 정보 없음| Q[되묻기]
  A -->|재조사 대상 없음| P
  A --> R["④ 카테고리 조사 루프 (LLM이 Tool 선택)<br/>findPlaces → assessPhotos / travelTime / searchWeb → submitRecommendations"]
  R --> V["⑤ 증거 검증 · 후보 저장"]
  V -.->|통과 0곳이면 범위를 바꿔 1회| R
  V --> P["⑥ 일정 계산 (서버)"]
  P --> S["⑦ 응답 작성 (LLM, 검증된 결과만)"]
```

**재조사는 메시지 단위로 일어난다**: 사용자가 취향·조건·약속 장소를 바꾸거나 결정한 곳을 "다른 데로 바꿔줘"라고 하면, 그 메시지의 run에서 **영향받은 카테고리만** 다시 조사한다. "케이크 예약 못 했어"는 그 업체를 제외하고 다른 곳을 찾을지 되묻는다. 이미 선택한 후보가 새 조건과 맞지 않으면 자동으로 바꾸지 않고 "재확인 필요"로 표시한다. 

**한 run 안의 재계획**: 조사 결과가 검증에서 모두 탈락해 0곳이면 서버가 범위를 바꿔 **카테고리당 1번만** 다시 조사한다 (`ResearchAttempt`). 전략은 LLM이 아니라 서버가 고른다.

| 조건 | 재조사 범위 | 후보 메모 |
|---|---|---|
| 케이크·꽃다발이고 출발지가 약속 장소에서 1.5km 넘게 떨어짐 | 출발지 주변에서 오는 길에 픽업할 곳 + 취향 단어 줄이기 + 안 쓴 업종 키워드 | "출발지(○○) 주변에서 찾은 후보" |
| 그 밖 (식당, 출발지 없음·가까움) | 약속 장소가 속한 구·인근 역으로 확대 + 취향 단어 줄이기 + 안 쓴 업종 키워드 | "범위를 넓혀 찾은 후보 — 이동시간 확인" |

업종 키워드는 서버가 정한 목록에서 첫 조사에 안 쓴 것을 권한다. 목록은 실제 검색 비교로 정했다 (SerpApi naver_maps, 강남역 기준 13회, [`docs/evidence/keyword-compare-20261128.json`](docs/evidence/keyword-compare-20261128.json)):

| 카테고리 | 키워드 (첫 조사 → 재조사) | 근거 |
|---|---|---|
| 꽃다발 | 꽃집 | 꽃집·꽃다발·꽃은 결과 70곳·상위가 같고, 리뷰는 '꽃집'에만 붙음(41곳 vs 0). '플라워샵'은 7곳에 미용실·카페가 섞임 → 키워드 대신 범위로 재조사 |
| 케이크 | 케이크 → 주문제작케이크 · 베이커리 | '케이크'는 카페 위주(전문점 5/70)지만 리뷰·방문자 사진이 붙음. '주문제작케이크'는 전문점 위주(18/23)지만 리뷰 0 — 정확도와 근거가 맞바뀜 |
| 식당 | 레스토랑 → 다이닝 · 맛집 | '맛집'='식당'(곱창·주점 위주). '레스토랑'·'다이닝'은 양식·파인다이닝 위주라 기념일 식사에 맞음 |

남은 시간이 45초 미만이거나 SerpApi 한도를 다 썼으면 재조사하지 않는다. 재조사로도 못 찾으면 "취향이나 지역을 조금 바꿔 말씀해 주세요"라고 답한다.

**루프가 도는 조건 / 끝나는 조건** (④): LLM이 Tool을 부르는 동안 반복하고, `submitRecommendations` 호출 · Tool 호출 없음 · 라운드/Tool/SerpApi 한도 · run 시간 초과 · 사용자 중지 중 하나면 끝난다. 한도에 걸리면 그때까지 검증된 후보만 저장하고 `PARTIAL`로 끝낸다.

### 취향과 위치 처리

| 대상 | 처리 | 결정 주체 |
|---|---|---|
| 구체적인 취향 (레터링, 도시락케이크, 비건, 룸, 오마카세) | 검색어에 넣는다 | LLM |
| 추상적인 취향 (감성, 고급스러운, 아기자기한, 파스텔톤) | 검색어에서 뺀다 (실측: '강남역 감성 케이크'도 70곳, 결과를 거르지 못함). 사진에서 보이는 특징으로 풀어 사진 판단 문장으로 확인하고 원래 단어를 남긴다. 예: `고급스러운 분위기(은은한 조명·격식 있는 테이블 세팅·정돈된 실내)` | LLM이 풀고, 판단 결과가 MATCH일 때만 서버가 이유로 인정 |
| 사진으로 취향 확인 실패 | 후보를 버리지 않고 **취향 일치 단계**로 순서를 낮춰 제시한다: 취향 확인됨(모두 MATCH) → 일부 확인 → 취향 미확인(UNKNOWN) → 사진 미확인. 사진상 취향과 다른(MISMATCH만) 후보만 제외. 숫자 점수가 아니라 단계이며 서버가 판단 결과로 정한다. 카드에 배지로 표시 | 서버 |
| 결과가 3곳 미만 | Tool 결과에 hint를 붙여 그 루프 안에서 검색어를 바꿔 다시 찾게 한다 | 서버 hint → LLM |
| 검색 범위 | 검색 중심(약속 장소)에서 **2.5km** 밖 결과는 버린다. 재조사 범위 확대 때는 **6km** (실측: '강남역 ○○' 90%가 1.5km 안, '강남구 ○○' 90%가 3.2km 안) | 서버 |
| 거리 근거 | 결과마다 약속 장소까지 직선거리를 붙이고 장소 관측에 기록 → "약속 장소에서 약 177m" 같은 이유가 근거로 검증됨 | 서버 |
| 범위를 넓힐 지역 | LLM이 짐작하지 않고, 약속 장소 주소에서 구·동 이름을 뽑아 준다 (예: 강남구 · 역삼동) | 서버 |

### LLM과 서버의 역할 경계

| LLM | 서버 코드 |
|---|---|
| 의도 해석, 검색어 결정, 조사할 후보 선택, 사진·리뷰 판단, 추천 이유·응답 문장 | 조건 적용 규칙, 상태 전이(선택·결정·제외), 호출 한도, 증거 검증, **모든 시각 계산** |

---

## 4. API

| Method | Path | 설명 |
|---|---|---|
| GET | `/api/health` | LLM·SerpApi 설정 여부 (값은 노출 안 함) |
| POST | `/api/sessions` | 세션 생성 |
| GET | `/api/sessions/{id}` | 조건·메시지·후보·일정·실행 상태 snapshot |
| POST | `/api/sessions/{id}/messages` `{clientRequestId?, text}` | 메시지 → 202 `{messageId, runId}`, 실행 중이면 409, 같은 clientRequestId는 중복 실행 안 함 |
| GET | `/api/sessions/{id}/events` | SSE (`run.progress`, `candidate.upserted`, `constraints.updated`, `itinerary.updated`, `message.completed`, `run.completed` …), `Last-Event-ID`로 재생 |
| PATCH | `/api/sessions/{id}/candidates/{cid}/selection` `{status, expectedVersion, time?, userArranged?}` | 선택 · 선택 취소 · 결정 · 제외. 버전 충돌 409, 잘못된 전이 422 |
| POST | `/api/sessions/{id}/candidates/{cid}/booking-check` `{date?, partySize?, productName?}` | 예약 가능 시간 조회 (선택·결정 후보만, 분당 3회, 10분 캐시) — §7 한계 참고 |
| POST | `/api/runs/{runId}/cancel` | 실행 중지 요청 |

오류 본문은 `{code, message}`. 제공자 원문 오류·키는 응답과 로그에 남기지 않는다(URL query 제거).

---

## 5. 실행 방법

요구 사항: **JDK 21**, **Node 20+**, **MySQL 8+**, (예약 시간 조회 시) Chrome

```bash
# 백엔드 — 설정 파일 작성 (따옴표 없이 KEY=value, git 제외)
cd backend
cp .env.example .env        # GMS_API_KEY, LLM_BASE_URL, SERPAPI_API_KEY, KAKAO_REST_API_KEY, DB_USERNAME, DB_PASSWORD
export JAVA_HOME=$(/usr/libexec/java_home -v 21)

./mvnw test                                            # 테스트 (H2, 외부 호출 없음)
./mvnw spring-boot:run                                 # MySQL로 실행 (planner DB·테이블 자동 생성)
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev  # MySQL 없이 H2 파일 DB로 실행

# 화면 (/api 는 8080으로 프록시)
cd frontend
npm install
npm run dev      # http://localhost:5173
npm test
```

사용 예: 첫 화면에서 준비할 항목을 고르고 "12월 5일 저녁 6시 강남역에서 친구 생일이야. 파스텔톤 케이크 찾아줘" → 후보 카드에서 [선택] → 오른쪽 [이걸로 결정]에서 픽업 시각 입력 → 일정 재계산.

---

## 6. 검증 결과

검증일 2026-11-28 · macOS · JDK 21(Temurin) · Node 25 · MySQL 9.6. Mock(가짜 LLM·fixture) 결과와 실제 외부 호출 결과를 구분한다.

### 자동 테스트 (외부 호출 없음) — 백엔드 53개 · 프런트 10개 PASS

```bash
cd backend && ./mvnw test      # Tests run: 53, Failures: 0
cd frontend && npm test        # 10 passed
```

| 요구사항 | 확인 항목 | 테스트 | 결과 |
|---|---|---|---|
| F1201·F1205 | 메시지 → 해석 → `findPlaces` → `submitRecommendations` → 응답 순서, 근거 URL이 Tool 결과의 링크, 선택 → 결정 → 일정 재계산 (가짜 LLM) | `ConversationFlowTest` | PASS |
| F1202 | LLM 없이 `ChatModel`만 교체해 전체 흐름 실행 | `ScriptedChatModel` 사용 테스트 | PASS |
| F1203 | Tool 어댑터 단위 동작: 카카오 경로 파싱·실패, SerpApi 웹 결과·키 없음, 이미지 허용 호스트, URL query 제거, naver_maps fixture 파싱, 영업시간 문구 해석 | `ToolAdaptersTest` · `NaverMapsParserTest` · `HoursParserTest` · `RouteFallbackTest` | PASS |
| F1205 | 관측이 없는 이유·MATCH 아닌 사진 판단 이유는 버림, URL은 서버가 채움 | `EvidenceValidatorTest` | PASS |
| F1206 | 첫 메시지만 조사, 시각만 바뀌면 재조사 없이 일정만, 바뀐 카테고리만 재조사, 결정 교체는 원문 인용이 있어야 함 | `ConstraintApplierTest` | PASS |
| F1206 재계획 | 첫 조사 0곳 → 재조사 1회만 실행 → 재조사 후보에 메모, 재조사 범위 선택(출발지/범위 확대/재조사 없음) | `RetryResearchFlowTest` · `ResearchAttemptTest` | PASS |
| 위치 | 검색 중심 반경 밖 결과 제외·적은 결과 hint, 약속 장소까지 거리, 주소에서 구·동 추출 (fixture 좌표) | `PlaceToolDistanceTest` | PASS |
| 취향 일치 단계 | 미확인 후보도 다른 근거가 있으면 유지, 확인됨 → 일부 → 미확인 순 3곳, 취향과 다른 후보 제외 | `RecommendationFitTest` | PASS |
| F1206 | 약속 시각 역산·버퍼·순서 비교, 영업 종료 후 픽업은 앞당기고 경고, 사용자 고정 시각, 이동시간 미확인 시 추정 숫자 미사용 | `ItineraryCalculatorTest` | PASS |
| API | 세션 생성·조회, 없는 세션 404, health에 키 값 미노출 | `SessionApiTest` | PASS |
| 예약 조회 | 선택 후보만, 미지원 예약처는 조회 안 함, 캐시·분당 한도, 날짜 미확인 시 시간 미표시 (가짜 리더) | `BookingServiceTest` | PASS |
| 화면 | SSE 중복·누락 이벤트 처리, 늦게 온 이전 버전이 최신 선택을 덮어쓰지 않음 | `reducer.test.ts` · `format.test.ts` | PASS |

### 실제 외부 호출 (GMS + SerpApi + 카카오)

```bash
PLANNER_LIVE=true ./mvnw test -Dtest=LiveSmokeIT    # 결과: target/live-smoke.json
```

| 시나리오 | 입력 | 결과 | 판정 |
|---|---|---|---|
| 케이크 1카테고리 E2E | "12월 5일 토요일 저녁 6시에 강남역에서 친구 생일 모임이 있어. 파스텔톤 레터링 케이크 파는 곳 찾아줘" | 51.8초, run `SUCCEEDED`. 조건 추출(약속 2026-12-05 18:00, 강남역, CAKE, 취향 "파스텔톤 레터링 케이크"). 후보 1곳, 이유 3개 모두 근거 URL(카카오채널·네이버 지도) + 근거 종류(CONFIRMED 2, INFERRED 1). 파스텔톤 여부·픽업 가능 여부·가격은 이유가 아닌 **확인 필요 메모**로 분리 | PASS |
| 같은 요청, 빠진 정보 전달 전·후 (2026-11-30) | 위와 동일 | 전 53초 / 후 79초, 둘 다 `SUCCEEDED`·후보 3곳. 업체 소개·메뉴·블로그 글 제목을 AI에 넘기도록 고친 뒤 **'레터링 케이크를 파는가' 근거가 0곳 → 3곳**(업체 소개 1, 웹 검색 2). 전에는 상품 근거가 업종 이름("케이크 전문점")뿐이었음. 취향 일치 MATCH 1곳 → 2곳. 남은 문제: 제3자 웹 페이지 문장을 "업체 소개에서"라고 적은 이유가 검증기를 통과함(문장과 출처 일치는 검사 안 함), 메뉴 정보·블로그 글 제목은 이번 실행에서 이유로 쓰이지 않음. 1회씩 비교 | PARTIAL (개선 확인) |

| 추상 취향 (식당) | "12월 5일 저녁 7시 강남역에서 부모님 결혼기념일 저녁 식사야. 고급스러운 분위기의 레스토랑 찾아줘" | 61초, `SUCCEEDED`. 검색어 `강남역 레스토랑`('고급스러운' 제외), 사진 판단 문장 `고급스러운 분위기(은은한 조명·격식 있는 테이블 세팅·정돈된 실내)`. 후보 1곳, 이유 3개(약속 장소에서 약 177m · 저녁 영업시간 · 예약 페이지). 사진으로 고급스러움을 확정하지 못해(UNKNOWN) 이유가 아닌 확인 필요 메모로 분리. 다만 사진 판단한 2곳 중 1곳만 제시됨 | PASS |
| 같은 요청, 취향 일치 단계 적용 후 | 위와 동일 | 56초, `SUCCEEDED`. **후보 1곳 → 3곳**. 1·2번 '취향 미확인'(사진 판단 UNKNOWN), 3번 '사진 미확인' 순. 응답에 "세 후보 모두 고급스러운 분위기인지는 확인하지 못했다"고 명시. 사진이 음식·테이블 위주라 분위기 판단은 여전히 어려움 | PASS (개선 확인) |

증빙: [`docs/evidence/live-smoke-20261128.json`](docs/evidence/live-smoke-20261128.json) · [`docs/evidence/live-abstract-preference-20261128.json`](docs/evidence/live-abstract-preference-20261128.json) · [`docs/evidence/live-preference-fit-20261128.json`](docs/evidence/live-preference-fit-20261128.json) · 키워드·거리 비교 [`docs/evidence/keyword-compare-20261128.json`](docs/evidence/keyword-compare-20261128.json). 이전 측정(2026-11-27): 같은 시나리오 43~51초, LLM 라운드당 2.2~3.3초, 사진 판단 1회 약 7.7초.

| 항목 | 판정 | 메모 |
|---|---|---|
| MySQL 기본 프로필 기동 | PASS | `planner` DB·테이블 자동 생성, 세션 저장 확인 |
| 화면 | PASS | 가짜 snapshot으로 3단 화면·결정 창·예약 결과 표시 확인 (`docs/screens/`) |
| 꽃·식당 카테고리, 3개 동시 요청 실호출 | NOT_TESTED | 외부 호출 절약. 3개 동시 요청 대비 run 제한을 180초로 둠 |
| Langfuse trace | PASS | 2026-11-30 실행 1건에서 observation 55개 수신. `planner.run` → `planner.research` → `chat gpt-6.1-sol`(GENERATION) / `execute_tool …`(TOOL) 계층 확인. `PLANNER_TRACING_ENABLED=true`로 켬 |
| Langfuse 본문(프롬프트·응답·Tool 인자) | PASS | 화면에서 확인. LLM 호출은 System/User/Assistant 대화로, Tool은 Input `query` / Output `places`로 표시됨. 조회 API가 410이라 UI로만 확인 가능 |
| 예약 가능 시간 조회 실페이지 | PARTIAL | 상품 목록·달력 열기는 확인, 날짜 선택 반영 실패 (§7) |

---

## 7. 고찰 요약 (F1207~F1209)

- **단일 vs 다중 Tool**: 단일 호출(`recordUserIntent`)은 자연어 대신 JSON 인자로 결과를 받는 "구조화 채널"로 쓸 때 가장 안정적이었다. 다중 연쇄(`findPlaces` → `assessPhotos` …)는 앞 결과가 다음 인자가 되므로 LLM이 placeId·URL을 지어낼 여지가 생긴다. 그래서 서버가 **호출 한도 · 인자 출처 검증 · 결과 검증**을 쥐어야 했다. 지연은 단일 2~3초, 다중은 카테고리당 40~50초(사진 판단이 대부분).
- **Spring AI 장점**: `ChatModel` 추상화로 벤더·테스트 교체가 쉽고, `@Tool`로 중첩 record 인자 스키마를 자동 생성하며, `ToolCallingManager`로 서버 주도 수동 루프를 만들 수 있다. Micrometer 기반이라 LLM·Tool 호출이 그대로 trace가 된다.
- **Spring AI 한계**: Responses API 모델은 2.1.0부터 있다(GMS 모델은 Chat Completions에서 Tool+reasoning 불가). 2.1의 `ChatModel.call`은 Tool을 자동 실행하지 않는다. 직접 생성한 모델은 관측이 기본 NOOP이다. okhttp/okio 버전 충돌을 직접 고정해야 했다.
- **AI Server 분리**: Planner API 서버(세션·상태·선택)와 AI 서버(해석·조사·응답)를 큐로 나누고, Tool은 MCP 서버로 분리한다(무거운 Playwright부터). 상태 변경·검증·시각 계산은 계속 서버 코드에 둔다.

전문: [`docs/consideration.md`](docs/consideration.md)

### 한계와 범위 밖

- **예약 가능 시간 조회**: Playwright로 네이버 예약 페이지를 요청 시에만 읽는다. 상품 목록 읽기는 실제 페이지에서 확인했지만, headless 브라우저에서 날짜 선택이 반영되지 않아 시간 목록은 아직 못 읽는다. 확인하지 못하면 시간을 보여주지 않고 **"확인 필요" + 예약 페이지 링크**로 안내한다.
- 실제 예약·주문·결제, 사용자 계정, 모바일 레이아웃, 카테고리 병렬 조사는 범위 밖이다.
- 영업시간은 조회 시점(오늘) 기준 문구라 약속 당일과 다를 수 있음을 화면에 표시한다.

---

## 8. 제출

`SpringAI_[주제명]_지역_반_성명1_성명2.zip` — `backend/.env`(키·DB 비밀번호), `node_modules/`, `target/`, `frontend/dist/`는 제외한다.
