package com.roulette.food_app.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import com.roulette.food_app.entity.RoundStatus;

/**
 * A round as one member sees it: vote counts, and only this member's own vote (BR-08).
 *
 * @param owner whether the member asking owns the group
 * @param timeZone the group's time zone, in which to show the times
 * @param title {@code null} if the owner entered none
 * @param closedAt {@code null} while the round is open
 * @param myVote ID of the restaurant the member voted for, or {@code null}
 * @param winner {@code null} while the round is open, and for "No decision today" (BR-10)
 * @param tied IDs of the restaurants that the winner was drawn from; empty if there was no tie
 */
public record RoundResult(
        long id,
        long groupId,
        String groupName,
        boolean owner,
        String timeZone,
        String title,
        LocalDate date,
        RoundStatus status,
        Instant closesAt,
        Instant closedAt,
        List<Option> options,
        Long myVote,
        Winner winner,
        List<Long> tied) {

    public record Option(long restaurantId, String name, long votes) {
    }

    public record Winner(long restaurantId, String name) {
    }
}
