# CLAUDE.md

이벤트 준비 플래너. 사용자의 한 문장에서 조건을 뽑아 꽃·케이크·식당 후보를 조사하고 일정을 계산한다.
구조·화면·API는 `README.md`, 설계 근거는 `docs/consideration.md`, 상세 명세는 `docs/event-agent-ui-implementation.md`에 있다.
이 파일은 그 문서들이 적지 않은 것 — 작업할 때 틀리기 쉬운 것만 담는다.

## 명령

```bash
cd backend
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
./mvnw test                                            # 56개, 외부 호출 없음 (H2 + fixture + ScriptedChatModel)
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev  # MySQL 없이 H2 파일 DB
PLANNER_LIVE=true ./mvnw test -Dtest=LiveSmokeIT       # 실호출. SerpApi 쿼터를 쓴다 — 함부로 돌리지 말 것
```

프론트는 `cd frontend && npm run dev` (5173, `/api`는 8080으로 프록시).

## 테스트를 돌리고 만드는 기준

판단 기준은 하나다 — **저장소에 파일이 남느냐.** 안 남으면 그냥 하고, 남으면 먼저 묻는다.

| 상황 | 행동 |
|---|---|
| 기존 테스트 실행 (`./mvnw test`) | 그냥 돌리고 결과만 보고한다. 사전 공지 불필요 — 공짜고 부작용 없다 |
| 일회성 확인 | scratchpad에서 돌린다. **저장소에 파일을 남기지 않는다.** 결과는 메시지로 보고하고, 의미 있으면 `README.md`의 검증 표에 한 줄 적는다 |
| 새 테스트 파일 생성 | 만들기 **전에** 무엇을 고정하려는지 말하고 동의를 받는다 |
| 돈·쿼터 드는 실행 (SerpApi, GMS) | 먼저 비용을 숫자로 밝히고 승인받는다. "확인해볼까요?"가 아니라 "SerpApi 8콜 + 토큰 $0.2 정도 듭니다" |

새 테스트가 회귀로 남을 가치가 있는지는 이렇게 가른다.

- **우리가 쓴 코드의 동작**을 고정한다 → 남긴다
- **남의 라이브러리·서비스가 어떻게 동작하나**를 확인한다 → 일회성이다. 한 번 알면 끝이므로 테스트가 아니라 아래 "함정"에 적는다

검증 결과 기록은 `README.md`의 검증 표(`PASS` / `PARTIAL` / `NOT_TESTED`)가 담당한다. 일회성 확인을 테스트 파일로 만들지 않는다.

## 함정

- **Jackson 3이다.** Boot 4는 `tools.jackson.databind`를 쓴다. `com.fasterxml.jackson.databind.ObjectMapper`는 클래스패스에 있어도 **bean이 없다**. 주입받을 땐 `tools.jackson.databind.json.JsonMapper`.
- **Spring AI autoconfigure 모듈이 없다.** starter 대신 `spring-ai-openai`만 쓴다. 따라서 `spring.ai.*` 프로퍼티는 **전부 무시된다.** 관련 기능은 bean으로 직접 등록해야 한다 (예: `LangfuseContentObservationFilter`).
- **Spring AI의 프롬프트 본문 핸들러는 span에 안 넣는다.** `ChatModelPromptContentObservationHandler`·`ChatModelCompletionObservationHandler`는 `logger.info()`만 호출한다. `ToolCallingContentObservationFilter`는 span에 넣지만 이름이 `spring.ai.tool.call.*`이라 Langfuse가 input/output으로 인식하지 못한다.
- **Langfuse 조회 API는 죽었다.** 단건 조회는 410 Gone, 목록(`/api/public/v2/observations`)은 input·output·usage·metadata를 안 준다. 본문 확인은 Langfuse UI로만 가능하다.
- **dev 프로필은 H2 파일 DB**(`./data/planner-dev`)다. 기본 프로필만 MySQL.
- **SerpApi는 run당 8콜 한도**다. 실호출 테스트를 습관적으로 돌리지 않는다.

## 코드 스타일

- 들여쓰기는 **탭**. 줄바꿈 LF.
- 주석·로그·사용자 문구는 **한국어**. 주석은 "무엇을"이 아니라 **"왜"**를 적는다 (기존 주석이 그렇게 되어 있으니 밀도를 맞춘다).
- 명세서 조항을 근거로 둔 코드에는 `(§7.4)`, `(F1204)`, `(D3)` 같은 참조를 단다. 기존 표기를 따른다.
- 프롬프트 본문은 `src/main/resources/prompts/*.st`에 있다. 자바 문자열에 하드코딩하지 않는다.

## 관측

- `PLANNER_TRACING_ENABLED=true`일 때만 Langfuse로 보낸다. 키는 `backend/.env`.
- 프롬프트에 출발지·약속 장소가 들어간다. **본문을 남기는 설정은 dev 프로필에서만** 켠다.
