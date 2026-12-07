package com.orca.backend.features.postpaid.service;

import java.time.Clock;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PostpaidProperties.class)
public class PostpaidClockConfig {

	@Bean
	Clock postpaidClock(PostpaidProperties properties) {
		var zone = properties.zoneId();
		return properties.clock().fixed().map(instant -> Clock.fixed(instant, zone)).orElseGet(() -> Clock.system(zone));
	}
}
