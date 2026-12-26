package com.roulette.food_app.dto;

import jakarta.validation.constraints.NotNull;

public record VoteRequest(@NotNull(message = "Restaurant is required") Long restaurantId) {
}
