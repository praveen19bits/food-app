package com.roulette.food_app.config;

import org.springframework.boot.micrometer.observation.autoconfigure.ObservationRegistryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.ServerRequestObservationContext;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;

/** Decides what is measured and traced (UC-045, UC-047). */
@Configuration(proxyBeanMethods = false)
public class ObservationConfig {

    /**
     * Observes the requests of users, and what happens within them. The jobs that look for work
     * every second, and the health checks of the platform, would otherwise produce nearly all
     * traces, and health checks would distort the error rate and the latency.
     */
    @Bean
    ObservationRegistryCustomizer<ObservationRegistry> onlyUserRequests() {
        return registry -> registry.observationConfig().observationPredicate((name, context) -> {
            if (context instanceof ServerRequestObservationContext request) {
                return !request.getCarrier().getRequestURI().startsWith("/actuator");
            }
            if (name.startsWith("lettuce")) {
                // The Redis driver names the request only after this check.
                return true;
            }
            Observation parent = registry.getCurrentObservation();
            return parent != null && !parent.isNoop();
        });
    }
}
