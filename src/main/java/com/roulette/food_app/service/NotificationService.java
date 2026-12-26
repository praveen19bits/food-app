package com.roulette.food_app.service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Tells every member the result of a closed round, once (UC-030 to UC-032, BR-11).
 *
 * <p>Works in two steps, both run by {@link BackgroundJobs}. The first creates one row per
 * member, the second sends the rows that are due. Every batch is a transaction of its own that
 * locks the rows it works on and skips rows that are locked. Several servers can therefore
 * work at the same time, and one that stops halfway leaves nothing undone or done twice.
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    static final int MAX_ATTEMPTS = 5;

    private static final int QUEUE_BATCH_SIZE = 10_000;
    private static final int SEND_BATCH_SIZE = 1_000;
    private static final int MAX_ERROR_LENGTH = 500;

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transaction;
    private final NotificationSender sender;
    private final Counter sent;
    private final Counter failedAttempts;
    private final Counter setAside;
    private final Timer delay;

    public NotificationService(
            JdbcClient jdbc,
            JdbcTemplate jdbcTemplate,
            TransactionTemplate transaction,
            NotificationSender sender,
            MeterRegistry meters) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
        this.transaction = transaction;
        this.sender = sender;
        this.sent = meters.counter("food.app.notifications", "outcome", "sent");
        this.failedAttempts = meters.counter("food.app.notifications", "outcome", "retried");
        this.setAside = meters.counter("food.app.notifications", "outcome", "failed");
        // Buckets up to twice the 5 minutes that NFR-08 allows.
        this.delay = Timer.builder("food.app.notifications.delay")
                .description("Time from the end of a round until a member was notified")
                .publishPercentileHistogram()
                .minimumExpectedValue(Duration.ofMillis(100))
                .maximumExpectedValue(Duration.ofMinutes(10))
                .register(meters);
    }

    private record Message(long roundId, long userId, int attempts, String winner, double secondsSinceClosed) {

        String text() {
            return messageFor(winner);
        }
    }

    private static String messageFor(String winner) {
        return winner == null ? "No decision today" : "Today's lunch: " + winner;
    }

    /** Creates a notification for each member of every round that has closed since the last run. */
    public void queueForClosedRounds() {
        List<Long> rounds = jdbc.sql("""
                        SELECT id FROM lunch_round
                        WHERE status = 'CLOSED' AND notifications_queued_at IS NULL ORDER BY closed_at
                        """)
                .query(Long.class)
                .list();
        for (long roundId : rounds) {
            while (Boolean.TRUE.equals(transaction.execute(status -> queueNextBatch(roundId)))) {
                // Each batch continues after the last member of the one before.
            }
        }
    }

    /** Returns whether to go on with the next batch of this round. */
    private boolean queueNextBatch(long roundId) {
        // The weaker NO KEY UPDATE still allows photos and payments to refer to the round.
        var groupId = jdbc.sql("""
                        SELECT group_id FROM lunch_round
                        WHERE id = ? AND notifications_queued_at IS NULL FOR NO KEY UPDATE SKIP LOCKED
                        """)
                .param(roundId)
                .query(Long.class)
                .optional();
        if (groupId.isEmpty()) {
            return false;
        }
        int queued = jdbc.sql("""
                        INSERT INTO notification
                            (round_id, user_id, status, attempts, next_attempt_at, created_at, updated_at)
                        SELECT ?, m.user_id, 'PENDING', 0, now(), now(), now() FROM membership m
                        WHERE m.group_id = ?
                          AND m.user_id > (SELECT coalesce(max(user_id), 0) FROM notification WHERE round_id = ?)
                        ORDER BY m.user_id LIMIT ?
                        ON CONFLICT (round_id, user_id) DO NOTHING
                        """)
                .params(roundId, groupId.get(), roundId, QUEUE_BATCH_SIZE)
                .update();
        if (queued == 0) {
            jdbc.sql("UPDATE lunch_round SET notifications_queued_at = now(), updated_at = now() WHERE id = ?")
                    .param(roundId)
                    .update();
        }
        return queued > 0;
    }

    /** Sends all notifications that are due, including those whose earlier attempt failed. */
    public void sendDue() {
        while (Boolean.TRUE.equals(transaction.execute(status -> sendNextBatch()))) {
            // Until a batch is not full.
        }
    }

    /** Returns whether there may be more to send. */
    private boolean sendNextBatch() {
        List<Message> batch = jdbc.sql("""
                        SELECT n.round_id, n.user_id, n.attempts, o.restaurant_name AS winner,
                               extract(epoch FROM now() - r.closed_at)::float8 AS seconds_since_closed
                        FROM notification n
                        JOIN lunch_round r ON r.id = n.round_id
                        LEFT JOIN round_option o ON o.round_id = r.id AND o.restaurant_id = r.winner_restaurant_id
                        WHERE n.status = 'PENDING' AND n.next_attempt_at <= now()
                        ORDER BY n.next_attempt_at LIMIT ?
                        FOR UPDATE OF n SKIP LOCKED
                        """)
                .param(SEND_BATCH_SIZE)
                .query(Message.class)
                .list();
        List<Object[]> delivered = new ArrayList<>(batch.size());
        for (Message message : batch) {
            try {
                sender.send(message.roundId(), message.userId(), message.text());
                delivered.add(new Object[] {message.roundId(), message.userId()});
                delay.record(Duration.ofMillis(Math.round(message.secondsSinceClosed() * 1000)));
            } catch (RuntimeException e) {
                recordFailure(message, e);
            }
        }
        if (!delivered.isEmpty()) {
            jdbcTemplate.batchUpdate("""
                    UPDATE notification SET status = 'SENT', attempts = attempts + 1, updated_at = now()
                    WHERE round_id = ? AND user_id = ?
                    """, delivered);
            sent.increment(delivered.size());
        }
        return batch.size() == SEND_BATCH_SIZE;
    }

    private void recordFailure(Message message, RuntimeException error) {
        int attempts = message.attempts() + 1;
        boolean giveUp = attempts >= MAX_ATTEMPTS;
        String description = String.valueOf(error);
        // After 15 and 30 seconds, then 1 and 2 minutes, so that a retry that succeeds is
        // still within the 5 minutes of NFR-08.
        jdbc.sql("""
                        UPDATE notification
                        SET status = ?, attempts = ?, last_error = ?, updated_at = now(),
                            next_attempt_at = now() + make_interval(secs => ?)
                        WHERE round_id = ? AND user_id = ?
                        """)
                .params(
                        giveUp ? "FAILED" : "PENDING",
                        attempts,
                        // PostgreSQL can't store a NUL character, and one here would undo the batch.
                        description.substring(0, Math.min(description.length(), MAX_ERROR_LENGTH)).replace("\0", ""),
                        15 << (attempts - 1),
                        message.roundId(),
                        message.userId())
                .update();
        (giveUp ? setAside : failedAttempts).increment();
        if (giveUp) {
            log.warn("Gave up notifying user {} about round {}", message.userId(), message.roundId(), error);
        }
    }

    /** Returns what the user was notified of in the last week, newest first, at most 20. */
    public List<NotificationResult> inbox(String userEmail) {
        // Starts from the user's groups, because notifications have no index by user.
        return jdbc.sql("""
                        SELECT r.id AS round_id, g.id AS group_id, g.name, r.closed_at, o.restaurant_name
                        FROM app_user u
                        JOIN membership m ON m.user_id = u.id
                        JOIN lunch_group g ON g.id = m.group_id
                        JOIN lunch_round r ON r.group_id = g.id AND r.round_date >= current_date - 7
                        JOIN notification n ON n.round_id = r.id AND n.user_id = u.id AND n.status = 'SENT'
                        LEFT JOIN round_option o ON o.round_id = r.id AND o.restaurant_id = r.winner_restaurant_id
                        WHERE u.email = ?
                        ORDER BY r.closed_at DESC LIMIT 20
                        """)
                .param(AuthService.normalizeEmail(userEmail))
                .query((row, rowNumber) -> new NotificationResult(
                        row.getLong("round_id"),
                        row.getLong("group_id"),
                        row.getString("name"),
                        messageFor(row.getString("restaurant_name")),
                        row.getObject("closed_at", OffsetDateTime.class).toInstant()))
                .list();
    }
}
