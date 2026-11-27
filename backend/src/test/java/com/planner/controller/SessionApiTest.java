package com.planner.controller;

import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class SessionApiTest {

	@Autowired
	MockMvc mvc;

	@Test
	void createThenSnapshot() throws Exception {
		String body = mvc.perform(post("/api/sessions"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.sessionId").value(matchesPattern("[0-9a-f-]{36}")))
			.andReturn().getResponse().getContentAsString();
		String sessionId = JsonPath.read(body, "$.sessionId");

		mvc.perform(get("/api/sessions/{id}", sessionId))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.sessionId").value(sessionId))
			.andExpect(jsonPath("$.constraints.version").value(0))
			.andExpect(jsonPath("$.messages").isEmpty())
			.andExpect(jsonPath("$.candidates").isEmpty())
			.andExpect(jsonPath("$.lastSeq").value(0));
	}

	@Test
	void unknownSessionReturns404WithCode() throws Exception {
		mvc.perform(get("/api/sessions/{id}", "does-not-exist"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("SESSION_NOT_FOUND"));
	}

	@Test
	void healthReportsConfigurationWithoutValues() throws Exception {
		mvc.perform(get("/api/health"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.ok").value(true))
			.andExpect(jsonPath("$.llmConfigured").isBoolean())
			.andExpect(jsonPath("$.serpApiConfigured").isBoolean());
	}

}
