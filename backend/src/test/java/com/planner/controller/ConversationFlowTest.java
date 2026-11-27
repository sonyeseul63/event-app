package com.planner.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.planner.ScriptedChatModel;
import com.planner.service.SessionStore;
import com.planner.service.external.FixtureSerpApiClient;
import com.planner.service.external.SerpApiClient;

/**
 * 메시지 → 해석 → 조사(Tool 연쇄) → 증거 검증 → 저장(MyBatis/H2) → 응답 → 선택 → 결정 → 일정 전체 흐름.
 * LLM은 ScriptedChatModel, SerpApi는 실측 fixture로 대체한다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ConversationFlowTest {

	@TestConfiguration
	static class Fakes {

		@Bean
		@Primary
		ScriptedChatModel scriptedChatModel() {
			return new ScriptedChatModel();
		}

		@Bean
		@Primary
		SerpApiClient fixtureSerpApiClient() {
			return new FixtureSerpApiClient();
		}

	}

	@Autowired
	MockMvc mvc;

	@Autowired
	ChatModel chatModel;

	@Autowired
	SessionStore store;

	@Test
	void messageToRecommendationToSelectionToItinerary() throws Exception {
		String sid = JsonPath.read(mvc.perform(post("/api/sessions")).andReturn().getResponse().getContentAsString(),
				"$.sessionId");

		// 1) 메시지 → 202 + runId
		String body = mvc
			.perform(post("/api/sessions/{id}/messages", sid).contentType(MediaType.APPLICATION_JSON)
				.content("{\"clientRequestId\":\"c1\",\"text\":\"강남역에서 12월 5일 저녁 6시, 레터링 케이크 찾아줘\"}"))
			.andExpect(status().isAccepted())
			.andReturn().getResponse().getContentAsString();
		String runId = JsonPath.read(body, "$.runId");

		// 같은 clientRequestId → run을 다시 만들지 않음 (AC-18)
		mvc.perform(post("/api/sessions/{id}/messages", sid).contentType(MediaType.APPLICATION_JSON)
			.content("{\"clientRequestId\":\"c1\",\"text\":\"강남역에서 12월 5일 저녁 6시, 레터링 케이크 찾아줘\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.runId").value(runId));

		String snapshot = awaitRun(sid);
		assertThat((String) JsonPath.read(snapshot, "$.activeRun.status")).isEqualTo("SUCCEEDED");
		assertThat((Integer) JsonPath.read(snapshot, "$.constraints.version")).isEqualTo(1);
		List<String> categories = JsonPath.read(snapshot, "$.constraints.categories");
		assertThat(categories).containsExactly("CAKE");

		// 증거 검증: place·hours 이유는 통과, 존재하지 않는 사진 판단 ref는 제외 (§7.4)
		List<Map<String, Object>> candidates = JsonPath.read(snapshot, "$.candidates");
		assertThat(candidates).hasSize(1);
		String cid = (String) candidates.get(0).get("id");
		assertThat(cid).isEqualTo("CAKE-" + ScriptedChatModel.CAKE_PLACE);
		List<String> claims = JsonPath.read(snapshot, "$.candidates[0].reasons[*].claim");
		assertThat(claims).containsExactly("강남역 근처 케이크 전문점이에요", "저녁 늦게까지 영업해요");
		List<String> urls = JsonPath.read(snapshot, "$.candidates[0].reasons[*].evidence.sourceUrl");
		assertThat(urls).allMatch(u -> u.startsWith("https://map.naver.com/"));
		assertThat((String) JsonPath.read(snapshot, "$.candidates[0].status")).isEqualTo("SUGGESTED");

		// 응답: 마지막 메시지는 LLM이 쓴 답 + 후보 참조
		List<String> lastIds = JsonPath.read(snapshot, "$.messages[-1].candidateIds");
		assertThat(lastIds).containsExactly(cid);
		assertThat((String) JsonPath.read(snapshot, "$.messages[-1].role")).isEqualTo("ASSISTANT");
		assertThat(((ScriptedChatModel) chatModel).calls).containsSubsequence("intent", "findPlaces",
				"submitRecommendations", "reply");

		// 2) DB 복원: 캐시를 비워도 MyBatis로 다시 읽힌다
		store.evictCache();
		mvc.perform(get("/api/sessions/{id}", sid))
			.andExpect(jsonPath("$.candidates[0].id").value(cid))
			.andExpect(jsonPath("$.messages.length()").value(2))
			.andExpect(jsonPath("$.constraints.meetingPlace.name").value("강남역"));

		// 3) 대화로 선택 ("1번으로 할게") → 같은 SelectionService (D10)
		mvc.perform(post("/api/sessions/{id}/messages", sid).contentType(MediaType.APPLICATION_JSON)
			.content("{\"text\":\"1번으로 할게\"}")).andExpect(status().isAccepted());
		snapshot = awaitRun(sid);
		assertThat((String) JsonPath.read(snapshot, "$.candidates[0].status")).isEqualTo("SELECTED");
		Integer version = JsonPath.read(snapshot, "$.candidates[0].version");

		// 4) 버튼으로 결정 + 시간 입력 → 일정의 고정점 (AC-06)
		String confirmed = mvc
			.perform(patch("/api/sessions/{id}/candidates/{cid}/selection", sid, cid).contentType(MediaType.APPLICATION_JSON)
				.content("{\"status\":\"CONFIRMED\",\"expectedVersion\":" + version
						+ ",\"time\":\"17:30\",\"userArranged\":true}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.candidate.status").value("CONFIRMED"))
			.andExpect(jsonPath("$.candidate.scheduledTime.source").value("USER_CONFIRMED"))
			.andReturn().getResponse().getContentAsString();
		List<String> kinds = JsonPath.read(confirmed, "$.itinerary.steps[*].kind");
		List<String> sources = JsonPath.read(confirmed, "$.itinerary.steps[*].timeSource");
		List<String> times = JsonPath.read(confirmed, "$.itinerary.steps[*].time");
		assertThat(kinds).containsExactly("PICKUP", "ARRIVE");
		assertThat(sources).containsExactly("USER_CONFIRMED", "APPOINTMENT");
		// 한국 시각으로 유지된다 (DB 복원 후에도 UTC로 틀어지지 않음)
		assertThat(times).containsExactly("2026-12-05T17:30:00+09:00", "2026-12-05T18:00:00+09:00");
		// 좌표를 모르는 약속 장소 → 이동시간 미확인, 숫자를 지어내지 않음 (AC-14)
		assertThat((Boolean) JsonPath.read(confirmed, "$.itinerary.partial")).isTrue();

		// 오래된 버전으로 변경 → 409
		mvc.perform(patch("/api/sessions/{id}/candidates/{cid}/selection", sid, cid).contentType(MediaType.APPLICATION_JSON)
			.content("{\"status\":\"SELECTED\",\"expectedVersion\":" + version + "}"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
	}

	private String awaitRun(String sid) throws Exception {
		for (int i = 0; i < 100; i++) {
			String s = mvc.perform(get("/api/sessions/{id}", sid)).andReturn().getResponse().getContentAsString();
			String st = JsonPath.read(s, "$.activeRun.status");
			if (!"RUNNING".equals(st)) {
				return s;
			}
			Thread.sleep(100);
		}
		throw new AssertionError("run did not finish");
	}

}
