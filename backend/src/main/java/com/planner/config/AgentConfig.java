package com.planner.config;

import java.time.Clock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.planner.service.external.booking.BookingPageReader;
import com.planner.service.external.booking.PlaywrightBookingPageReader;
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

	/**
	 * 예약 가능 시간 조회용 브라우저 (§8.4). 기본은 설치된 Chrome(channel=chrome)이라 브라우저를 따로 내려받지 않는다.
	 * Chrome이 없으면 PLAYWRIGHT_CHANNEL을 비워 Playwright 내장 Chromium을 쓴다.
	 */
	@Bean
	@ConditionalOnMissingBean
	BookingPageReader bookingPageReader(@Value("${planner.booking.browser-channel:chrome}") String channel) {
		return new PlaywrightBookingPageReader(channel);
	}

	/** run 실행용. 세션당 active run은 1개로 제한한다 (§7.1). */
	@Bean(destroyMethod = "shutdownNow")
	ExecutorService agentExecutor() {
		return Executors.newVirtualThreadPerTaskExecutor();
	}

}
