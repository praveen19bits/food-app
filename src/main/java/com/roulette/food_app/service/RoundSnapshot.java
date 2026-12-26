package com.roulette.food_app.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * What all members of a group see of a round, at one moment. Never says who voted (BR-08).
 *
 * @param closedAt {@code null} while the round is open
 * @param winnerId {@code null} while the round is open, or if nobody voted
 */
record RoundSnapshot(
        long id,
        LocalDate date,
        String title,
        Instant closesAt,
        Instant closedAt,
        Long winnerId,
        List<RoundResult.Option> options) {

    boolean isOpen() {
        return closedAt == null;
    }

    RoundResult.Winner winner() {
        return options.stream()
                .filter(option -> winnerId != null && option.restaurantId() == winnerId)
                .map(option -> new RoundResult.Winner(option.restaurantId(), option.name()))
                .findFirst()
                .orElse(null);
    }

    /** Returns the restaurants the winner was drawn from, or an empty list if there was no tie. */
    List<Long> tied() {
        if (winnerId == null) {
            return List.of();
        }
        long most = options.stream().mapToLong(RoundResult.Option::votes).max().orElse(0);
        List<Long> leaders = options.stream()
                .filter(option -> option.votes() == most)
                .map(RoundResult.Option::restaurantId)
                .toList();
        return leaders.size() > 1 ? leaders : List.of();
    }
}
