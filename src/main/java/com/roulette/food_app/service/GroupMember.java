package com.roulette.food_app.service;

import java.time.ZoneId;

/** A logged-in user together with a group that they are known to belong to. */
public record GroupMember(long userId, long groupId, String groupName, ZoneId timeZone, boolean owner) {
}
