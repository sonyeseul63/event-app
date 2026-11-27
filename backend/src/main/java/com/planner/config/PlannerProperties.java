package com.planner.config;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 외부 설정. 키 값은 환경변수로만 주입하고 로그에 남기지 않는다. */
@ConfigurationProperties("planner")
public record PlannerProperties(Llm llm, SerpApi serpapi, Agent agent) {

	public record Llm(String baseUrl, String apiKey, String model, String reasoningEffort) {

		public boolean configured() {
			return hasText(baseUrl) && hasText(apiKey) && hasText(model);
		}

	}

	public record SerpApi(String apiKey, int maxCallsPerRun) {

		public boolean configured() {
			return hasText(apiKey);
		}

	}

	public record Agent(int maxRoundsPerCategory, int maxToolCallsPerCategory, Duration runTimeout) {
	}

	private static boolean hasText(String value) {
		return value != null && !value.isBlank();
	}

}
