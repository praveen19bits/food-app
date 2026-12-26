package com.roulette.food_app.service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

/**
 * Reads rounds with their vote counts, at most once a second per round and server.
 *
 * <p>Thousands of members watch a large group's round and ask for it every second. They all
 * share one count, which is at most a second old. That is well within the 5 seconds that
 * BR-16 allows (UC-026, UC-027, NFR-02). A member's own vote never comes from here.
 */
@Component
public class RoundSnapshots {

    private static final Duration MAX_AGE = Duration.ofSeconds(1);

    private final JdbcClient jdbc;

    /** While one request counts, others that ask for the same round wait for its result. */
    private final Cache<Long, RoundSnapshot> cache =
            Caffeine.newBuilder().expireAfterWrite(MAX_AGE).maximumSize(10_000).build();

    public RoundSnapshots(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Returns the round as it was at most a second ago. The round must exist. */
    RoundSnapshot get(long roundId) {
        return cache.get(roundId, this::read);
    }

    /** Returns the round as it is now, and shows it to everyone else on this server too. */
    RoundSnapshot refresh(long roundId) {
        RoundSnapshot current = read(roundId);
        cache.put(roundId, current);
        return current;
    }

    private RoundSnapshot read(long roundId) {
        // The state is read before the votes. In the other order, a close in between would
        // show a winner next to counts from before the last votes.
        RoundSnapshot round = jdbc.sql("""
                        SELECT round_date, title, closes_at, closed_at, winner_restaurant_id
                        FROM lunch_round WHERE id = ?
                        """)
                .param(roundId)
                .query((row, rowNumber) -> {
                    OffsetDateTime closedAt = row.getObject("closed_at", OffsetDateTime.class);
                    return new RoundSnapshot(
                            roundId,
                            row.getObject("round_date", LocalDate.class),
                            row.getString("title"),
                            row.getObject("closes_at", OffsetDateTime.class).toInstant(),
                            closedAt == null ? null : closedAt.toInstant(),
                            row.getObject("winner_restaurant_id", Long.class),
                            List.of());
                })
                .single();
        return new RoundSnapshot(
                roundId, round.date(), round.title(), round.closesAt(), round.closedAt(), round.winnerId(), count(roundId));
    }

    /** Returns every restaurant offered in the round with its number of votes. */
    List<RoundResult.Option> count(long roundId) {
        return jdbc.sql("""
                        SELECT o.restaurant_id, o.restaurant_name,
                               (SELECT count(*) FROM vote v
                                WHERE v.round_id = o.round_id AND v.restaurant_id = o.restaurant_id) AS votes
                        FROM round_option o WHERE o.round_id = ? ORDER BY o.restaurant_id
                        """)
                .param(roundId)
                .query((row, rowNumber) -> new RoundResult.Option(
                        row.getLong("restaurant_id"), row.getString("restaurant_name"), row.getLong("votes")))
                .list();
    }
}
