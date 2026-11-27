package com.planner.config;

import java.time.Clock;
import java.time.ZoneId;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

	public static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

	/** 일정 계산·테스트를 위해 시계를 주입한다. */
	@Bean
	Clock clock() {
		return Clock.system(SEOUL);
	}

}
