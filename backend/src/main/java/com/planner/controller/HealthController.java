package com.planner.controller;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.planner.config.PlannerProperties;

@RestController
public class HealthController {

	private final PlannerProperties properties;

	public HealthController(PlannerProperties properties) {
		this.properties = properties;
	}

	/** 설정 여부만 알려 주고 값은 노출하지 않는다. */
	@GetMapping("/api/health")
	public Map<String, Object> health() {
		return Map.of("ok", true, "llmConfigured", properties.llm().configured(), "serpApiConfigured",
				properties.serpapi().configured());
	}

}
