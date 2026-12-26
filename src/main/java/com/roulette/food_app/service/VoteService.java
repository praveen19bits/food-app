package com.roulette.food_app.service;

import java.time.format.DateTimeFormatter;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.roulette.food_app.exception.ConflictException;
import com.roulette.food_app.exception.InvalidRequestException;
import com.roulette.food_app.exception.ResourceNotFoundException;
import com.roulette.food_app.exception.VoteRateLimitedException;
import com.roulette.food_app.service.BusinessMetrics.VoteOutcome;

/**
 * Records votes so that each member has exactly one per round, whatever is retried, sent twice
 * or sent at the last moment (UC-019 to UC-024).
 */
@Service
public class VoteService {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final GroupAccess access;
    private final VoteRateLimiter rateLimiter;
    private final RoundCloser closer;
    private final RoundSnapshots snapshots;
    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final BusinessMetrics metrics;

    public VoteService(
            GroupAccess access,
            VoteRateLimiter rateLimiter,
            RoundCloser closer,
            RoundSnapshots snapshots,
            JdbcClient jdbc,
            TransactionTemplate transaction,
            BusinessMetrics metrics) {
        this.access = access;
        this.rateLimiter = rateLimiter;
        this.closer = closer;
        this.snapshots = snapshots;
        this.jdbc = jdbc;
        this.transaction = transaction;
        this.metrics = metrics;
    }

    /**
     * Makes this restaurant the member's one vote in the round, replacing an earlier one (BR-06).
     *
     * <p>Can be repeated safely. Repeating a vote that was saved in time succeeds even after
     * the round has closed, because the member's vote did count (UC-024).
     *
     * @throws VoteRateLimitedException if the member votes too fast (BR-15)
     * @throws ResourceNotFoundException if the round does not exist or the user is not in its group
     * @throws InvalidRequestException if the round does not offer the restaurant
     * @throws ConflictException if the round is closed (BR-07); the message names the result
     */
    public VoteResult vote(long roundId, long restaurantId, String userEmail) {
        // Before anything that needs the database, so that a flood costs others nothing.
        if (!rateLimiter.tryAcquire(userEmail)) {
            metrics.voted(VoteOutcome.RATE_LIMITED);
            throw new VoteRateLimitedException("You're voting too fast, please slow down");
        }
        GroupMember member = access.requireRoundMember(roundId, userEmail);
        // The round's restaurants never change, so this needs no lock.
        String name = jdbc.sql("SELECT restaurant_name FROM round_option WHERE round_id = ? AND restaurant_id = ?")
                .params(roundId, restaurantId)
                .query(String.class)
                .optional()
                .orElseThrow(() -> new InvalidRequestException("This restaurant is not part of the round"));

        VoteOutcome outcome = transaction.execute(status -> save(roundId, member.userId(), restaurantId));
        if (outcome == VoteOutcome.ROUND_CLOSED
                && currentVote(roundId, member.userId()).equals(Optional.of(restaurantId))) {
            outcome = VoteOutcome.REPEATED;
        }
        metrics.voted(outcome);
        if (outcome == VoteOutcome.ROUND_CLOSED) {
            throw votingClosed(roundId, member);
        }
        return new VoteResult(restaurantId, name);
    }

    /** Returns {@link VoteOutcome#ROUND_CLOSED}, without saving, if the round is no longer open. */
    private VoteOutcome save(long roundId, long userId, long restaurantId) {
        // Votes share this lock with each other, but closing the round waits for all of them.
        // Without it, a vote could be saved after the winner was determined.
        boolean open = jdbc.sql("""
                        SELECT 1 FROM lunch_round
                        WHERE id = ? AND status = 'OPEN' AND closes_at > clock_timestamp()
                        FOR SHARE
                        """)
                .param(roundId)
                .query(Integer.class)
                .optional()
                .isPresent();
        if (!open) {
            return VoteOutcome.ROUND_CLOSED;
        }
        // First vote, changed vote and retry are one statement, so simultaneous requests
        // can't create a second row (BR-05). A retry leaves the row as it is, and returns none.
        // PostgreSQL sets xmax on the new version of an updated row; on an inserted one it is 0.
        return jdbc.sql("""
                        INSERT INTO vote (round_id, user_id, restaurant_id, created_at, updated_at)
                        VALUES (?, ?, ?, now(), now())
                        ON CONFLICT (round_id, user_id)
                        DO UPDATE SET restaurant_id = excluded.restaurant_id, updated_at = excluded.updated_at
                        WHERE vote.restaurant_id <> excluded.restaurant_id
                        RETURNING xmax = 0 AS first
                        """)
                .params(roundId, userId, restaurantId)
                .query(Boolean.class)
                .optional()
                .map(first -> first ? VoteOutcome.FIRST : VoteOutcome.CHANGED)
                .orElse(VoteOutcome.REPEATED);
    }

    private Optional<Long> currentVote(long roundId, long userId) {
        return jdbc.sql("SELECT restaurant_id FROM vote WHERE round_id = ? AND user_id = ?")
                .params(roundId, userId)
                .query(Long.class)
                .optional();
    }

    private ConflictException votingClosed(long roundId, GroupMember member) {
        // The closing time may have passed only just now, before the job has picked a winner.
        closer.closeIfDue(roundId);
        RoundSnapshot round = snapshots.refresh(roundId);
        String time = TIME.format(round.closedAt().atZone(member.timeZone()));
        String result = round.winner() == null ? "No decision today" : "Winner: " + round.winner().name();
        return new ConflictException("Voting closed at " + time + ". " + result);
    }
}
