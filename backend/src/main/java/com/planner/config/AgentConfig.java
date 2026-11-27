package com.planner.config;

import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.planner.service.itinerary.ItineraryCalculator;

@Configuration
public class AgentConfig {

	/** 서버가 통제하는 수동 Tool 루프 (D3). Tool 호출도 관측 구간으로 남긴다. */
	@Bean
	ToolCallingManager toolCallingManager(ObservationRegistry registry) {
		return ToolCallingManager.builder().observationRegistry(registry).build();
	}

	@Bean
	ItineraryCalculator itineraryCalculator(Clock clock) {
		return new ItineraryCalculator(clock);
	}

	/** run 실행용. 세션당 active run은 1개로 제한한다 (§7.1). */
	@Bean(destroyMethod = "shutdownNow")
	ExecutorService agentExecutor() {
		return Executors.newVirtualThreadPerTaskExecutor();
	}

}
