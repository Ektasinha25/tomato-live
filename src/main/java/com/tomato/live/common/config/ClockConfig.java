package com.tomato.live.common.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * One shared Clock. Code asks the clock for "now" instead of calling
 * System.currentTimeMillis(), so unit tests can plug in a fake clock and move
 * time forward (for example 61 seconds) without really waiting.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
