# Event Planning Agent (Spring AI)

대화로 약속 조건을 쌓으면 Agent가 꽃·케이크·식당 후보를 뒤에서 조사·판단해 **장소 + 추천 이유 + 증거 링크**를 제시하고, 약속 시각 기준 권장 픽업 시각을 계산한다.

- 설계 명세: [`docs/event-agent-ui-implementation.md`](docs/event-agent-ui-implementation.md)
- 스택: Spring Boot 4.1 · Spring AI 2.1 (GMS Responses API, `gpt-6.1-sol`) · SerpApi · Langfuse(OTLP) · Vue 3 (예정)

## 구성

```text
backend/    Spring Boot 백엔드
frontend/   Vue 3 + TS (예정)
docs/       명세
```

## 실행 (backend)

요구 사항: **JDK 21 이상** (JDK 8로는 빌드되지 않음)

```bash
cd backend
cp .env.example .env      # 키 입력 (따옴표 없이)
./mvnw test               # 테스트 (외부 키 불필요)
./mvnw spring-boot:run    # http://localhost:8080/api/health
```

## 진행 상황

| 단계 | 내용 | 상태 |
|---|---|---|
| P0 | GMS Responses·사진 판단·중첩 Tool 인자·Langfuse·SerpApi 실측 | ✅ |
| P1 | 프로젝트 골격, 도메인 모델, 인메모리 저장소, 세션 API | ✅ |
| P2 | Tool 어댑터 (SerpApi·카카오 경로·Playwright 예약 조회) | ⏳ |
| P3 | Agent 워크플로, 증거 검증 | ⏳ |
| P4 | 일정 계산 | ⏳ |
| P5 | 메시지 API + SSE | ⏳ |
| P6 | Vue 화면 | ⏳ |
| P7 | Langfuse 연동·실측 | ⏳ |
