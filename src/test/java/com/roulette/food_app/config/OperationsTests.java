package com.roulette.food_app.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;

import com.roulette.food_app.ApiIT;

import io.micrometer.core.instrument.MeterRegistry;

class OperationsTests extends ApiIT {

    @Autowired
    private ApplicationContext context;

    @Autowired
    private MeterRegistry meters;

    @Test
    void healthIsPublicAndCoversTheDatabaseAndRedis() {
        assertThat(ok(get(null, "/actuator/health")).body().get("status").asString()).isEqualTo("UP");
        assertThat(ok(get(null, "/actuator/health/liveness")).body().get("status").asString()).isEqualTo("UP");
        assertThat(ok(get(null, "/actuator/health/readiness")).body().get("status").asString()).isEqualTo("UP");
    }

    @Test
    void serverThatStopsTakingTrafficReportsItselfNotReady() {
        AvailabilityChangeEvent.publish(context, ReadinessState.REFUSING_TRAFFIC);
        try {
            assertThat(get(null, "/actuator/health/readiness").status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            // Restarting the server would not help, so it is still alive.
            ok(get(null, "/actuator/health/liveness"));
        } finally {
            AvailabilityChangeEvent.publish(context, ReadinessState.ACCEPTING_TRAFFIC);
        }
        ok(get(null, "/actuator/health/readiness"));
    }

    @Test
    void otherOperationalEndpointsAreNotPublic() {
        assertThat(get(null, "/actuator/metrics").status()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(get(null, "/actuator/env").status()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void fourGoldenSignalsAreMeasured() {
        get(null, "/api/groups");

        // Latency, traffic and errors: one timer, by route and status.
        assertThat(meters.find("http.server.requests").tag("status", "401").timer()).isNotNull();
        // Saturation
        assertThat(meters.find("hikaricp.connections.active").gauge()).isNotNull();
        assertThat(meters.find("hikaricp.connections.pending").gauge()).isNotNull();
        assertThat(meters.find("jvm.memory.used").gauge()).isNotNull();
        assertThat(meters.find("process.cpu.usage").gauge()).isNotNull();
    }

    /** Spring Security answers it before it reaches a controller, which is where routes usually come from. */
    @Test
    void logoutIsMeasuredUnderItsRoute() {
        ok(post(signup("Sam"), null, "/api/auth/logout"));

        // The response can arrive just before the request is measured
        await().untilAsserted(() -> assertThat(meters.find("http.server.requests")
                .tags("method", "POST", "uri", "/api/auth/logout", "status", "204")
                .timer()).isNotNull());
    }

    /** They would drown the traces of users, and a server that is starting would count as errors. */
    @Test
    void healthChecksAreNeitherMeasuredNorTraced() {
        Response health = ok(get(null, "/actuator/health/liveness"));

        assertThat(health.headers().getFirst("X-Trace-Id")).isNull();
        assertThat(meters.find("http.server.requests").timers())
                .noneSatisfy(timer -> assertThat(timer.getId().getTag("uri")).startsWith("/actuator/health"));
    }

    @Test
    void responseNamesItsTraceAndContinuesTheCallersTrace() {
        String own = get(null, "/api/groups").headers().getFirst("X-Trace-Id");
        assertThat(own).matches("[0-9a-f]{32}");

        String callersTrace = "4bf92f3577b34da6a3ce929d0e0e4736";
        Response continued = send(
                org.springframework.http.HttpMethod.GET,
                null,
                null,
                java.util.Map.of("traceparent", "00-" + callersTrace + "-00f067aa0ba902b7-01"),
                "/api/groups");
        assertThat(continued.headers().getFirst("X-Trace-Id")).isEqualTo(callersTrace);
    }
}
