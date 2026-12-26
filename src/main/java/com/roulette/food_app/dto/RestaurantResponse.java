package com.roulette.food_app.dto;

import com.roulette.food_app.service.RestaurantResult;

public record RestaurantResponse(Long id, String name) {

    public static RestaurantResponse from(RestaurantResult result) {
        return new RestaurantResponse(result.id(), result.name());
    }
}
