package com.roulette.food_app.config;

import org.junit.jupiter.api.Test;

import com.roulette.food_app.BaseIT;

class SpaFallbackTests extends BaseIT {

    @Test
    void unknownClientRouteServesTheSpaShellForReactRouterToHandle() {
        restTestClient
                .get()
                .uri("/home")
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(String.class)
                .value(body -> org.assertj.core.api.Assertions.assertThat(body).contains("<html"));
    }

    @Test
    void unknownApiPathStillReturnsAnErrorResponse() {
        restTestClient.get().uri("/api/does-not-exist").exchange().expectStatus().is4xxClientError();
    }
}
