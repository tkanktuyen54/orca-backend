package com.orca.backend.features.postpaid;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * Shared clock fixture for postpaid tests. {@code @Import(PostpaidTestClock.Config.class)} replaces {@code postpaidClock} with this
 * clock, which stands still at {@link #DEFAULT_INSTANT} until a test moves it. Call {@link #reset()} in {@code @BeforeEach}
 * because the Spring test context, and so the clock, is shared between test methods.
 */
public final class PostpaidTestClock extends Clock {

	public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
	/** 10:00 in Viet Nam on 2026-04-15, the instant the contract uses as example (K5). */
	public static final Instant DEFAULT_INSTANT = Instant.parse("2026-04-15T03:00:00Z");

	private volatile Instant instant = DEFAULT_INSTANT;

	@Override
	public ZoneId getZone() {
		return ZONE;
	}

	@Override
	public Clock withZone(ZoneId zone) {
		return Clock.fixed(instant, zone);
	}

	@Override
	public Instant instant() {
		return instant;
	}

	public void reset() {
		instant = DEFAULT_INSTANT;
	}

	public void set(Instant value) {
		instant = value;
	}

	public void advance(Duration duration) {
		instant = instant.plus(duration);
	}

	/** Moves to {@code date} at 10:00 business time. */
	public void setDate(LocalDate date) {
		instant = date.atTime(LocalTime.of(10, 0)).atZone(ZONE).toInstant();
	}

	public LocalDate today() {
		return today(instant);
	}

	/** Business date of {@code value} in {@link #ZONE}. */
	public static LocalDate today(Instant value) {
		return LocalDate.ofInstant(value, ZONE);
	}

	/** {@code dd/MM}, the date format of history and notification sentences. */
	public static String dayMonth(LocalDate date) {
		return date.format(DateTimeFormatter.ofPattern("dd/MM"));
	}

	@TestConfiguration(proxyBeanMethods = false)
	public static class Config {

		@Bean
		@Primary
		PostpaidTestClock postpaidTestClock() {
			return new PostpaidTestClock();
		}
	}
}
