package com.roulette.food_app.service;

/**
 * @param timeZone IANA time zone name, already validated
 * @param ownerEmail email of the logged-in user, who becomes the owner
 */
public record CreateGroupCmd(String name, String timeZone, String ownerEmail) {
}
