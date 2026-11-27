# 고찰 보고서 (F1207 ~ F1209)

- 대상: Event Planning Agent (Spring Boot 4.1 + Spring AI 2.1, GMS `gpt-6.1-sol` Responses API)
- 기준일: 2026-11-28
- 수치 출처: `docs/event-agent-ui-implementation.md` §13 PoC 측정(2026-11-27), README의 실호출 결과(케이크 1카테고리 43~51초). 이 문서를 쓰면서 새로 측정하지는 않았다.

## F1207. 단일 Tool 호출과 다중 Tool 호출 비교

### 이 프로젝트에서의 두 구조

| 구분 | 단일 Tool 호출 | 다중 Tool 연쇄 호출 |
|---|---|---|
| 사례 | ① 요청 해석: `recordUserIntent` 1회 (`IntentInterpreter`) | ④ 카테고리 조사: `findPlaces` → `assessPhotos` / `travelTime` / `searchWeb` → `submitRecommendations` (`CategoryResearchPlanner`) |
| 입력 | 사용자 메시지 + 현재 조건 + 후보 목록 | 앞 Tool의 결과(placeId, 좌표, ref)가 다음 Tool의 입력 |
| LLM 호출 수 | 1회 (재시도 포함 최대 3라운드) | 카테고리당 최대 5라운드, Tool 최대 10회 |
| 결과 형태 | 연산 목록(SET/ADD/SELECT_CANDIDATE…) → 서버가 적용 | 검증을 통과한 후보 ≤ 3개 + 이유별 근거 |
| 지연 | 라운드당 2.2~3.3초 | 1카테고리 약 35~50초 (사진 판단 1회 7.7초가 가장 큼) |
| 실패 시 | ASK로 되물음 | 한도 도달 시 그때까지 검증된 후보만 저장, run `PARTIAL` |

### 차이

1. **데이터 의존성**: 단일 호출은 입력이 모두 처음부터 주어진다. 다중 호출은 다음 Tool의 인자가 앞 Tool 결과에 있어야만 만들어진다(예: `assessPhotos(placeId)`의 placeId는 `findPlaces` 결과에만 있다). 그래서 LLM이 인자를 지어낼 여지가 생기고, 서버는 `RunContext`(이번 run의 관측 저장소)에 없는 placeId·URL을 거부한다.
2. **근거 연결**: 단일 호출의 결과는 "사용자가 한 말"이 근거라서 별도 검증이 적다. 다중 호출의 최종 추천은 여러 Tool 결과를 종합하므로, 이유마다 `observationRef`를 달게 하고 `EvidenceValidator`가 그 관측이 실제로 있었는지, 사진 판단이면 `MATCH`였는지 확인한다. P0에서 URL은 맞지만 근거 없는 이유가 통과한 사례가 있어 이 규칙을 추가했다.
3. **비용·지연**: 다중 호출은 라운드마다 앞선 대화(Tool 결과 포함)를 다시 보내므로 입력 토큰이 누적된다. 사진 판단은 Tool 내부에서 비전 모델을 한 번 더 부르므로 지연의 대부분을 차지한다.
4. **제어 지점**: 단일 호출은 "한 번 부르고 결과를 해석"하면 끝이다. 다중 호출은 라운드·Tool 수·SerpApi 호출 수·run 타임아웃·취소를 서버 루프에서 매 라운드 확인해야 한다(D3, 수동 루프).

### 결론

- **단일 Tool**은 "구조화된 결과 채널"로 쓰는 것이 가장 안정적이었다. 자연어 응답을 파싱하는 대신 Tool 인자(JSON 스키마)로 받으면 형식 오류가 거의 없다.
- **다중 Tool**은 LLM이 순서를 고르게 두되, 서버가 (a) 호출 한도, (b) 인자 출처 검증, (c) 결과 검증을 쥐고 있어야 한다. 이 셋이 없으면 무한 루프·환각 URL·근거 없는 추천이 그대로 사용자에게 간다.
- 시간 계산처럼 정답이 정해진 일은 Tool이 아니라 서버 코드(`ItineraryCalculator`)로 뺐다. LLM에 맡기면 숫자 오류가 나고, 다중 호출 라운드만 늘어난다.

## F1208. Spring AI 적용의 장점과 한계

### 장점

| 항목 | 내용 |
|---|---|
| 벤더 추상화 | 모델 생성은 `config/LlmConfig` 한 곳. 나머지 코드는 `ChatModel`, `ToolCallingChatOptions`, `Prompt`, `Message`만 쓴다. 테스트는 `ScriptedChatModel`로 바꿔 끼워 LLM 없이 대화 흐름을 검증한다. |
| Tool 선언 | `@Tool`/`@ToolParam` + `ToolCallbacks.from(...)`으로 메서드를 Tool로 노출하고, record 인자(중첩 리스트 포함)의 JSON 스키마를 자동 생성한다(V2 검증). |
| 수동 루프 지원 | `ToolCallingManager.executeToolCalls`로 Tool 실행과 LLM 호출을 분리할 수 있어 서버 주도 실행(F1205)과 한도·진행 표시·검증 삽입이 쉽다. |
| 관측 | Micrometer Observation 기반이라 LLM 호출·Tool 실행이 자동으로 span이 되고, OTLP로 Langfuse에 보낼 수 있다(V3 검증). |
| Spring 생태계 | 설정(`@ConfigurationProperties`), 트랜잭션, MyBatis DAO, SSE(`SseEmitter`)와 같은 애플리케이션 안에서 자연스럽게 결합된다. |

### 한계 (실제로 부딪힌 것)

| 항목 | 내용 | 대응 |
|---|---|---|
| 버전 의존 | Responses API 모델(`OpenAiResponsesChatModel`)은 2.1.0부터 있다. 2.0.x에는 없음. GMS의 `gpt-6.1-sol`은 Chat Completions에서 Tool + reasoning을 함께 쓸 수 없어 Responses가 필수였다. | 2.1.0 고정. 출시 직후 버전이라 스트리밍·오류 매핑은 미검증(V6). |
| 자동 Tool 실행 비활성 | 2.1의 `ChatModel.call`은 Tool을 직접 실행하지 않는다. 기본 동작을 기대하면 Tool 호출 응답만 받고 끝난다. | 수동 루프로 오히려 통제를 얻음(D3). |
| 관측 기본값 | 모델을 직접 생성하면 `ObservationRegistry`가 기본 `NOOP`이라 trace가 안 나온다. | Boot의 registry를 주입. |
| 의존성 충돌 | OpenTelemetry exporter(okhttp 5)와 openai-java(okhttp 4)가 함께 올라와 okio 버전이 내려가면 런타임 오류. | `pom.xml`에서 okio 3.16 고정. |
| 구조화 출력 | `outputSchema` 경로는 이 모델에서 미검증. | 결과를 Tool 인자로 받는 방식(D4)으로 우회. |
| 프롬프트 본문 관측 | 기본 설정으로는 Langfuse에 프롬프트·응답 본문이 남지 않고, 직접 생성한 모델에 autoconfig 설정이 적용되는지도 별도 확인이 필요하다. | 개발 프로필에서만 켜는 것으로 정리. |
| 멀티모달 | 사진 판단은 `Media`로 넘기면 `input_image`로 변환되지만, 이미지 URL을 바로 넘기기보다 서버에서 내려받아 byte로 전달해야 안정적이었다(V1). | `ImageFetcher`에서 허용 호스트만 내려받음. |

## F1209. AI Server 분리 시 확장 구조

현재는 하나의 Spring Boot 애플리케이션 안에 API(Client), Planner, Tool, Service가 모두 있다. 사용자·후보 상태 관리와 LLM 실행을 분리하면 다음과 같이 나눌 수 있다.

```mermaid
flowchart LR
  Web[Vue 화면] -->|REST + SSE| API[Planner API 서버<br/>세션·후보·일정·선택 PATCH]
  API -->|run 요청 / 취소| Q[(작업 큐)]
  Q --> AI[AI 서버<br/>IntentInterpreter · CategoryResearchPlanner · ReplyWriter]
  AI -->|MCP| T1[장소·사진 Tool 서버<br/>SerpApi · 이미지 판단]
  AI -->|MCP| T2[경로 Tool 서버<br/>카카오]
  AI -->|MCP| T3[예약 조회 Tool 서버<br/>Playwright]
  AI -->|결과 이벤트| API
  API --> DB[(MySQL)]
  AI -.trace.-> LF[Langfuse]
  API -.trace.-> LF
```

| 경계 | 지금 | 분리 후 |
|---|---|---|
| Planner API ↔ AI | 같은 JVM의 메서드 호출 (`ConversationPlanner.run`) | 큐 기반 비동기 요청. AI 서버는 "조건 스냅숏 + 후보 목록"을 받고 "연산 목록 / 검증된 후보 / 응답 문구"를 이벤트로 돌려준다. 상태 변경(버전 검사, 상태 전이)은 계속 API 서버만 한다. |
| AI ↔ Tool | `ToolCallbacks.from(new PlaceTool(...))` (in-process) | Spring AI MCP Client ↔ MCP Server. Tool 정의(@Tool)는 그대로 두고 서버만 옮긴다. Playwright처럼 무겁고 격리가 필요한 Tool을 먼저 분리한다. |
| 관측 | 하나의 trace | trace context를 큐 메시지 헤더로 전파해 API → AI → Tool이 한 trace로 이어지게 한다. |
| 증거 검증 | `RunContext` 메모리 | run 단위 관측 저장소를 AI 서버 안에 두고, 검증을 통과한 결과만 API로 보낸다. URL 레지스트리가 서버 경계를 넘지 않게 한다. |

**이렇게 나누는 이유**

- **확장 단위가 다르다**: API는 가볍고 요청이 많다. AI 실행은 run당 수십 초이며 외부 API·LLM 쿼터에 묶인다. AI 서버만 늘리거나 큐 동시 실행 수로 쿼터를 지킬 수 있다.
- **장애 격리**: LLM·SerpApi·브라우저 장애가 세션 조회·선택 PATCH를 막지 않는다(지금도 선택 PATCH는 run 실행 중 허용하도록 설계했다).
- **병렬화**: 카테고리 조사를 독립 작업으로 나눠 두었으므로(카테고리별 관측 구간) 분리 후에는 카테고리 단위로 병렬 실행할 수 있다. 가장 느린 사진 판단부터 병렬화 대상이다.
- **보안 경계**: 예약 조회 브라우저는 별도 서버에서 허용 호스트만 나가도록 네트워크를 제한할 수 있다.

**바꾸지 않는 원칙**: 시각 계산·상태 전이·증거 검증은 LLM 밖(서버 코드)에 둔다. 서버를 나눠도 LLM이 결정하는 범위는 "다음 Tool 선택, 판단 문장, 응답 문구"로 같다.
