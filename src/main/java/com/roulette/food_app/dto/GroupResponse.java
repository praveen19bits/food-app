package com.roulette.food_app.dto;

import com.roulette.food_app.service.GroupResult;

public record GroupResponse(Long id, String name, String timeZone, Long ownerId) {

    public static GroupResponse from(GroupResult result) {
        return new GroupResponse(result.id(), result.name(), result.timeZone(), result.ownerId());
    }
}
