package com.roulette.food_app.service;

/**
 * A group as its members see it.
 *
 * @param owner whether the user asking is the group's owner
 * @param todaysRound {@code null} until the owner has opened one
 */
public record GroupDetails(long id, String name, String timeZone, boolean owner, TodaysRound todaysRound) {

    public record TodaysRound(long id) {
    }
}
