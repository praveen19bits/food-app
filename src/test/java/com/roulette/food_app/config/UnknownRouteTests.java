package com.roulette.food_app.config;

import org.junit.jupiter.api.Test;

import com.roulette.food_app.BaseIT;

class UnknownRouteTests extends BaseIT {

    @Test
    void unknownRouteIsRejected() {
        // anyRequest().denyAll() means an unmapped path is rejected before resource
        // resolution even runs; for an unauthenticated caller that surfaces as 401,
        // not 404, which also avoids confirming whether the route exists.
        restTestClient.get().uri("/home").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void unknownApiPathReturnsAnErrorResponse() {
        restTestClient.get().uri("/api/does-not-exist").exchange().expectStatus().is4xxClientError();
    }
}
