package com.roulette.food_app.service;

import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.random.RandomGenerator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Closes rounds and picks their winner (UC-013 to UC-015, UC-018).
 *
 * <p>A round is closed by whoever notices first that it is over: the job that runs every
 * second, a member who opens it, or the owner. All of them come here, and the lock on the
 * round makes sure that only one of them decides.
 */
@Component
public class RoundCloser {

    private static final Logger log = LoggerFactory.getLogger(RoundCloser.class);

    private final JdbcClient jdbc;
    private final RoundSnapshots snapshots;
    private final BusinessMetrics metrics;
    private final RandomGenerator random;

    @Autowired
    public RoundCloser(JdbcClient jdbc, RoundSnapshots snapshots, BusinessMetrics metrics) {
        // Unpredictable, so that nobody can tell in advance who wins a tie.
        this(jdbc, snapshots, metrics, new SecureRandom());
    }

    RoundCloser(JdbcClient jdbc, RoundSnapshots snapshots, BusinessMetrics metrics, RandomGenerator random) {
        this.jdbc = jdbc;
        this.snapshots = snapshots;
        this.metrics = metrics;
        this.random = random;
    }

    /** Closes the round now, on the owner's request (BR-04). Does nothing if it is closed already. */
    @Transactional
    public void close(long roundId) {
        close(roundId, true);
    }

    /** Closes the round if its closing time has passed. */
    @Transactional
    public void closeIfDue(long roundId) {
        close(roundId, false);
    }

    /** Returns the rounds that should be closed by now, longest overdue first. */
    public List<Long> findDue() {
        return jdbc.sql("SELECT id FROM lunch_round WHERE status = 'OPEN' AND closes_at <= now() ORDER BY closes_at")
                .query(Long.class)
                .list();
    }

    private void close(long roundId, boolean early) {
        // Waits for votes that are being saved right now, and keeps new ones out until the
        // round is closed. The count below is therefore final. All servers compare with the
        // database's clock, so they agree on when a round is over.
        var closesAt = jdbc.sql("""
                        SELECT closes_at FROM lunch_round
                        WHERE id = ? AND status = 'OPEN' AND (closes_at <= clock_timestamp() OR ?)
                        FOR UPDATE
                        """)
                .params(roundId, early)
                .query(OffsetDateTime.class)
                .optional();
        if (closesAt.isEmpty()) {
            return;
        }
        List<RoundResult.Option> options = snapshots.count(roundId);
        Long winner = pickWinner(options);
        // A round that closes by itself did so at its closing time, even if this runs later.
        // Notifying the members is left to a job, so the owner doesn't wait for it (UC-016).
        jdbc.sql("""
                        UPDATE lunch_round
                        SET status = 'CLOSED', closed_at = least(closes_at, clock_timestamp()),
                            winner_restaurant_id = ?, updated_at = now()
                        WHERE id = ?
                        """)
                .params(winner, roundId)
                .update();
        metrics.roundClosed(
                outcome(options),
                options.stream().mapToLong(RoundResult.Option::votes).sum());
        log.info("Closed round {}, winner {}", roundId, winner);
    }

    /**
     * Returns the restaurant with the most votes, drawn at random if several have the same
     * number (BR-09), or {@code null} if nobody voted (BR-10).
     */
    Long pickWinner(List<RoundResult.Option> options) {
        List<Long> leaders = leaders(options);
        return leaders.isEmpty() ? null : leaders.get(random.nextInt(leaders.size()));
    }

    private static BusinessMetrics.RoundOutcome outcome(List<RoundResult.Option> options) {
        return switch (leaders(options).size()) {
            case 0 -> BusinessMetrics.RoundOutcome.NO_VOTES;
            case 1 -> BusinessMetrics.RoundOutcome.WINNER;
            default -> BusinessMetrics.RoundOutcome.TIE;
        };
    }

    /** Returns the restaurants with the most votes; none if nobody voted. */
    private static List<Long> leaders(List<RoundResult.Option> options) {
        long most = options.stream().mapToLong(RoundResult.Option::votes).max().orElse(0);
        return options.stream()
                .filter(option -> most > 0 && option.votes() == most)
                .map(RoundResult.Option::restaurantId)
                .toList();
    }
}
