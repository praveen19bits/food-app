package com.roulette.food_app.service;

import java.time.Instant;

/**
 * One line of "My groups" (UC-006, UC-008).
 *
 * @param owner whether the user asking is the group's owner
 * @param openRound {@code null} when members can't vote right now
 */
public record GroupSummary(long id, String name, String timeZone, boolean owner, OpenRound openRound) {

    public record OpenRound(long id, Instant closesAt) {
    }
}
