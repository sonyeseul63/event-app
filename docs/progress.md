# 진행 상황 / 이어서 할 일

- 기준일: 2026-11-28
- 저장소: `planner-spring/` (원격 `lab.ssafy.com/sonyeseuljam/trip_springai_gwangju_03_son_chae`, `master`). **아직 push 안 함.**
- 마지막 커밋: `3d14f9f` (아래 변경은 아직 커밋 전)

## 단계별 상태

| 단계 | 내용 | 상태 |
|---|---|---|
| P0 | GMS Responses·사진 판단·중첩 Tool 인자·Langfuse·SerpApi 실측 | ✅ |
| P1 | 골격, 도메인, MyBatis DAO, 세션 API | ✅ 회원 기능 제거 (명세상 불필요) |
| P2 | Tool 어댑터, 영업시간 해석, 예약 시간 조회(Playwright) | ✅ / 예약 조회 날짜 선택 🔄 |
| P3 | Planner (해석·조사 루프·증거 검증·응답) | ✅ |
| P4 | 일정 계산 | ✅ |
| P5 | 메시지 API + SSE + 선택 API + 예약 조회 API | ✅ |
| P6 | Vue 화면 (기존 celebrate. 디자인, 3단) | ✅ 데스크톱만 |
| P7 | 고찰 문서·README ✅ · Langfuse 재확인·병렬 비교 ⏳ (선택) | 🔄 |

테스트: 백엔드 53개, 프런트 10개 통과 (외부 호출 없음). 실호출 테스트(`LiveSmokeIT`, `LiveBookingIT`)는 `PLANNER_LIVE=true`일 때만.

## 2026-11-28 변경

- **회원 기능 제거**: `/api/members`, `MemberTool`·`MemberService`·`MemberDao`·`member` 테이블, 세션의 `memberId`, 홈의 회원 번호 입력. 출발지는 대화로만 받는다. 기존 DB의 `member` 테이블·`member_id` 열은 남아 있어도 동작한다(새 DB에는 만들지 않음).
- **3단 화면(A안)**: `WorkspacePage` + `PlannerSidebar`(조건 칩·대화·입력) / `CandidatesPanel`·`CandidateCard`(카테고리 탭·이유·근거·확인 필요·선택·제외·되돌리기) / `TimelinePanel`(일정·내 선택·결정·예약 시간 확인) + `ItineraryMap`(Leaflet 번호 마커·점선) + `ConfirmDialog`. 예전 2단 컴포넌트 삭제. 모바일 레이아웃은 범위에서 제외.
- **예약 가능 시간 조회** (`BookingService`, `PlaywrightBookingPageReader`, `BookingUrls`): 선택·결정 후보만, 허용 호스트(네이버 예약)만, 세션당 분당 3회, 10분 캐시, 날짜 선택 미확인 시 시간 미표시. 대화 연산 `CHECK_BOOKING`도 같은 서비스를 lock 밖에서 호출.
- **고찰 문서**: `docs/consideration.md` (F1207~F1209).
- **run 제한 90초 → 180초**: 카테고리 1개에 40~50초라 3개 동시 요청 시 마지막 카테고리가 잘리던 문제.
- **README 재작성** (제출용: 명세 요약, 기본/심화 기능, 검증 결과, 고찰 요약). 실호출 E2E 1회: 케이크 51.8초 SUCCEEDED (`docs/evidence/live-smoke-20261128.json`).
- **재계획(재조사)**: 검증 통과 0곳이면 카테고리당 1회 다시 조사 (`ResearchAttempt`: 케이크·꽃다발은 출발지 주변, 그 밖은 범위 확대 + 첫 조사에 안 쓴 업종 키워드). 키워드 목록은 SerpApi 13회 비교로 정함: 꽃집 / 케이크→주문제작케이크·베이커리 / 레스토랑→다이닝·맛집 (`docs/evidence/keyword-compare-20261128.json`). 남은 시간 45초 미만·SerpApi 한도 소진 시 생략. 실호출 미검증.
- **취향·위치**: 추상 취향은 검색어에서 빼고 사진 판단 문장으로 풀기(프롬프트), 결과 3곳 미만이면 hint로 루프 안 재검색, 검색 반경 2.5km(재조사 확대 6km) 밖 제외, 약속 장소까지 거리를 근거로 기록, 범위 확대 지역은 주소의 구·동에서 추출. 실호출 1회 확인(식당, 61초).
- **취향 일치 단계**: 사진 판단 UNKNOWN 후보도 다른 근거가 있으면 버리지 않고 단계를 낮춰 제시(확인됨→일부→미확인→사진 미확인, MISMATCH만 제외). 같은 요청 실호출 비교: 후보 1곳 → 3곳.
- **MySQL**: `ssafy` 계정으로 기본 프로필 기동·세션 저장 확인 (`backend/.env`).
- **환경**: `backend/.env` 생성 (상위 폴더 `.env`의 키를 옮김, git 제외). `mvnw`·`node_modules/.bin` 실행 권한이 빠져 있어 복구(`chmod +x mvnw`, `npm ci`).

## 남은 일

| 항목 | 메모 |
|---|---|
| 예약 조회 날짜 선택 | headless에서 날짜 칸 클릭이 반영되지 않음. UA를 일반 브라우저로 바꿈(미검증). 확인: `PLANNER_LIVE=true ./mvnw test -Dtest=LiveBookingIT` (페이지 1곳). 안 되면 `setHeadless(false)`로 비교 |
| Langfuse | 최상위 `planner.run` 구간이 조회 결과에 안 보임 → 확인 (`PLANNER_TRACING_ENABLED=true`) |
| 성능 (선택) | 카테고리 1개 40~50초 (사진 판단이 대부분) → 병렬 처리 비교. 제출 요건 아님 |
| 추천 품질 | 검색어 구성·사진 판단 대상 선정 개선 |
| 커밋·push | 커밋 여부와 GitLab 업로드 결정 |

## 실행 방법 (요약)

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21)
# 백엔드 (MySQL 없이)
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
# 화면
cd frontend && npm install && npm run dev   # http://localhost:5173
```
