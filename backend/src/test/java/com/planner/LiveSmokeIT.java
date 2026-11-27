package com.planner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * 실호출 스모크 테스트 (GMS + SerpApi + 카카오 + Langfuse). PLANNER_LIVE=true 일 때만 실행한다.
 * SerpApi 쿼터를 쓰므로 CI에서 돌리지 않는다. 결과는 target/live-smoke.json 에 남긴다.
 */
@EnabledIfEnvironmentVariable(named = "PLANNER_LIVE", matches = "true")
@SpringBootTest(properties = { "planner.llm.base-url=${LLM_BASE_URL}", "planner.llm.api-key=${GMS_API_KEY}",
		"planner.llm.model=${LLM_MODEL}", "planner.serpapi.api-key=${SERPAPI_API_KEY}",
		"management.tracing.export.otlp.enabled=${PLANNER_TRACING_ENABLED:false}",
		"management.tracing.sampling.probability=1.0",
		"management.opentelemetry.tracing.export.schedule-delay=1s",
		"management.opentelemetry.tracing.export.otlp.endpoint=${LANGFUSE_BASE_URL:http://localhost}/api/public/otel/v1/traces",
		"management.opentelemetry.tracing.export.otlp.headers.Authorization=Basic ${LANGFUSE_BASIC_AUTH:}" })
@AutoConfigureMockMvc
class LiveSmokeIT {

	@Autowired
	MockMvc mvc;

	@Test
	void cakeRecommendationEndToEnd() throws Exception {
		String sid = JsonPath.read(mvc.perform(post("/api/sessions")).andReturn().getResponse().getContentAsString(),
				"$.sessionId");
		long started = System.currentTimeMillis();
		mvc.perform(post("/api/sessions/{id}/messages", sid).contentType(MediaType.APPLICATION_JSON)
			.content("{\"text\":\"12월 5일 토요일 저녁 6시에 강남역에서 친구 생일 모임이 있어. 파스텔톤 레터링 케이크 파는 곳 찾아줘\"}"));
		String snapshot = null;
		for (int i = 0; i < 240; i++) {
			snapshot = mvc.perform(get("/api/sessions/{id}", sid)).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
			if (!"RUNNING".equals(JsonPath.read(snapshot, "$.activeRun.status"))) {
				break;
			}
			Thread.sleep(500);
		}
		Files.writeString(Path.of("target/live-smoke.json"), snapshot, StandardCharsets.UTF_8);
		System.out.println("LIVE elapsed ms=" + (System.currentTimeMillis() - started));
		assertThat((String) JsonPath.read(snapshot, "$.activeRun.status")).isIn("SUCCEEDED", "PARTIAL");
		assertThat((Integer) JsonPath.read(snapshot, "$.candidates.length()")).isGreaterThan(0);
	}

}
