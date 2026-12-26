package com.roulette.food_app.service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * One page of a group's past rounds, newest first (UC-017).
 *
 * @param nextBefore the date to ask for to get the next page, or {@code null} on the last one
 */
public record RoundHistory(List<PastRound> rounds, LocalDate nextBefore) {

    /** @param winner {@code null} for "No decision today" */
    public record PastRound(long id, LocalDate date, String title, Instant closedAt, String winner) {
    }
}
