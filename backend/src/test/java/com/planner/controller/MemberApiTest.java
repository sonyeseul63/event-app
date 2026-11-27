package com.planner.controller;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/** 회원 CRUD (MemberDao, MyBatis + H2). */
@SpringBootTest
@AutoConfigureMockMvc
class MemberApiTest {

	@Autowired
	MockMvc mvc;

	@Test
	void crud() throws Exception {
		String body = mvc
			.perform(post("/api/members").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"a@test.dev\",\"name\":\"손예슬\",\"homeAddress\":\"신촌역\",\"preferences\":\"파스텔톤\"}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.memberId").isNumber())
			.andReturn().getResponse().getContentAsString();
		Integer id = JsonPath.read(body, "$.memberId");

		mvc.perform(get("/api/members/{id}", id)).andExpect(jsonPath("$.preferences").value("파스텔톤"));
		mvc.perform(put("/api/members/{id}", id).contentType(MediaType.APPLICATION_JSON).content("{\"preferences\":\"화이트톤\"}"))
			.andExpect(jsonPath("$.preferences").value("화이트톤"))
			.andExpect(jsonPath("$.name").value("손예슬"));

		// 회원 세션 생성 (MemberTool이 이 회원 정보를 쓴다)
		mvc.perform(post("/api/sessions").contentType(MediaType.APPLICATION_JSON).content("{\"memberId\":" + id + "}"))
			.andExpect(status().isCreated());

		mvc.perform(post("/api/members").contentType(MediaType.APPLICATION_JSON)
			.content("{\"email\":\"a@test.dev\",\"name\":\"중복\"}")).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("EMAIL_EXISTS"));

		mvc.perform(delete("/api/members/{id}", id)).andExpect(status().isNoContent());
		mvc.perform(get("/api/members/{id}", id)).andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));
	}

}
