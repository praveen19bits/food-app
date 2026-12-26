package com.roulette.food_app.config;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ClockConfig {

    /** Lets tests decide what time it is. */
    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }
}
