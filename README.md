# Event Planning Agent (Spring AI)

대화로 약속 조건을 쌓으면 Agent가 꽃·케이크·식당 후보를 뒤에서 조사·판단해 **장소 + 추천 이유 + 증거 링크**를 제시하고,
사용자가 고른 후보로 약속 시각 기준 **권장 픽업 시각**을 계산한다.

- 설계 명세: [`docs/event-agent-ui-implementation.md`](docs/event-agent-ui-implementation.md)
- 스택: Java 21 · Spring Boot 4.1 · Spring AI 2.1 (GMS Responses API, `gpt-6.1-sol`) · MyBatis · MySQL · SerpApi · 카카오 · Langfuse(OTLP) · Vue 3

## 프로젝트 구조 (역할 단위 패키지)

```text
backend/src/main/java/com/planner/
  controller/   REST API (Client 역할): 세션·메시지·후보·SSE·회원
  planner/      다중 Tool 호출 흐름 관리 (서버 주도 실행)
                ConversationPlanner ① 해석 → ② 조건 적용 → ③ 후보 연산 → ④ 조사 → ⑥ 일정 → ⑦ 응답
                IntentInterpreter, CategoryResearchPlanner, ConstraintApplier, EvidenceValidator, ReplyWriter
                RunContext = 이번 실행의 Tool 결과 저장소 (Resource)
  tool/         LLM이 호출하는 Tool (하나의 책임, 로직은 service에 위임)
                PlaceTool · PhotoTool · WebSearchTool · RouteTool · RecommendationTool · MemberTool · IntentTool
  service/      비즈니스 로직 / 외부 API 연동
                external/ SerpApi · 카카오 · 이미지 다운로드 · naver_maps 파서 · 영업시간 문구 해석
                itinerary/ 일정 계산기 (결정론적, LLM 사용 안 함)
  dao/          MyBatis Mapper (MemberDao, SessionDao) + resources/mapper/*.xml
  config/       LLM Client(ChatModel), Prompt 템플릿, Tool 루프·실행기, 설정값
  domain/, dto/ 모델
backend/src/main/resources/
  prompts/*.st  프롬프트 원문 (intent · research · photo-assess · reply)
  schema.sql    member · planner_session · planner_message · planner_candidate
```

## 명세서 요구사항 대응

| 번호 | 요구사항 | 구현 |
|---|---|---|
| F1201 (필수) | Client / Tool / Resource / Prompt 역할 분리 | Client=`controller`, Tool=`tool`, Resource=`planner.RunContext`(Tool 실행 결과·근거 관측) + DB, Prompt=`resources/prompts` + `config.PromptConfig` |
| F1202 (필수) | Spring AI 연동, 벤더 비종속 | `config.LlmConfig`에서만 OpenAI Responses 모델을 만들고, 나머지는 `ChatModel` 인터페이스와 공통 `ToolCallingChatOptions`만 사용 |
| F1203 (필수) | 단일 Tool (기존 기능·외부 API) | 회원 정보 조회 `MemberTool`(MemberDao), 외부 API `PlaceTool`·`WebSearchTool`·`RouteTool` |
| F1204 (필수) | 다중 Tool 연쇄 호출 | `findPlaces` 결과의 placeId·좌표 → `assessPhotos` / `travelTime` / `searchWeb` → `submitRecommendations`. `getMemberProfile` → `recordUserIntent`(집 주소를 출발지로) |
| F1205 (필수) | Tool 결과 기반 응답 | 이유마다 Tool 결과의 관측 참조(`observationRef`)를 요구하고 서버가 검증(`EvidenceValidator`). 증거 URL은 LLM이 아니라 서버가 채움. `ReplyWriter`는 검증된 결과만 보고 답을 씀 |
| F1206 (심화) | Planner | `ConversationPlanner`가 호출 순서를 고정하고, 조건이 바뀐 카테고리만 조사해 불필요한 호출을 막음. 라운드·Tool·SerpApi 호출 한도, run 타임아웃 |
| F1207~F1209 (심화) | 고찰 | `docs/`에 작성 예정 |

## 실행

요구 사항: **JDK 21 이상**, **Node 20 이상**, 로컬 **MySQL 8** (`planner` DB는 처음 접속할 때 자동 생성)

```bash
# 백엔드
cd backend
cp .env.example .env                                   # 키·DB 계정 입력 (따옴표 없이)
./mvnw test                                            # 테스트 (H2 사용, 외부 키·MySQL 불필요)
./mvnw spring-boot:run                                 # MySQL로 실행 (제출·시연)
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev  # MySQL 없이 H2 파일 DB로 실행 (개발)

# 화면 (Vue 3 + TS, /api 는 8080으로 프록시)
cd frontend
npm install
npm run dev      # http://localhost:5173
npm test         # 리듀서·포맷 단위 테스트
```

| 화면 | |
|---|---|
| 추천 카드 (이유·근거·확인 필요) | `docs/screens/01-recommendation.png` |
| 결정 + 시간 입력 | `docs/screens/02-confirm-dialog.png` |
| 결정 후 준비 일정 | `docs/screens/03-confirmed-itinerary.png` |
| 모바일 | `docs/screens/04-mobile-chat.png`, `05-mobile-side.png` |

실제 API로 끝까지 확인하려면 (SerpApi 쿼터 사용):

```bash
PLANNER_LIVE=true ./mvnw test -Dtest=LiveSmokeIT   # 결과: target/live-smoke.json
```

## API

| Method | Path | 설명 |
|---|---|---|
| GET | `/api/health` | LLM·SerpApi 설정 여부 |
| POST | `/api/members` · GET/PUT/DELETE `/api/members/{id}` | 회원 |
| POST | `/api/sessions` `{memberId?}` | 세션 생성 |
| GET | `/api/sessions/{id}` | 조건·메시지·후보·일정·실행 상태 snapshot |
| POST | `/api/sessions/{id}/messages` `{clientRequestId?, text}` | 메시지 → 202 `{messageId, runId}` (실행 중이면 409) |
| GET | `/api/sessions/{id}/events` | SSE: `run.progress`, `candidate.upserted`, `constraints.updated`, `itinerary.updated`, `message.completed`, `run.completed` … (`Last-Event-ID` 재생) |
| PATCH | `/api/sessions/{id}/candidates/{cid}/selection` `{status, expectedVersion, time?, userArranged?}` | 선택 / 선택 취소 / 결정 / 제외 |
| POST | `/api/sessions/{id}/candidates/{cid}/booking-check` | 예약 가능 시간 조회 (준비 중, 501 + 예약 링크) |
| POST | `/api/runs/{runId}/cancel` | 실행 중지 요청 |

## 진행 상황

| 단계 | 내용 | 상태 |
|---|---|---|
| P0 | GMS Responses·사진 판단·중첩 Tool 인자·Langfuse·SerpApi 실측 | ✅ |
| P1 | 골격, 도메인, MyBatis DAO, 세션·회원 API | ✅ |
| P2 | Tool 어댑터 (SerpApi·카카오·사진), 영업시간 해석 | ✅ (Playwright 예약 조회 제외) |
| P3 | Planner (해석·조사 루프·증거 검증·응답) | ✅ 실호출 검증 (케이크 1카테고리 43~51초) |
| P4 | 일정 계산 | ✅ |
| P5 | 메시지 API + SSE + 선택 API | ✅ |
| P6 | Vue 화면 (대화·카드·선택·결정·일정, SSE, 모바일 탭) | ✅ |
| P7 | Langfuse 확인·실측·병렬 처리 비교, 고찰 문서 | ⏳ |
