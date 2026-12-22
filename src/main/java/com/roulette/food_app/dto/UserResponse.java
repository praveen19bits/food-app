package com.roulette.food_app.dto;

import com.roulette.food_app.service.UserResult;

public record UserResponse(Long id, String name, String email) {

    public static UserResponse from(UserResult result) {
        return new UserResponse(result.id(), result.name(), result.email());
    }
}
