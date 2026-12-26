package com.roulette.food_app.service;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.roulette.food_app.exception.ConflictException;
import com.roulette.food_app.exception.ResourceNotFoundException;

/** Records simulated payments (UC-038, UC-039). No payment provider is involved. */
@Service
public class PaymentService {

    private final JdbcClient jdbc;
    private final GroupAccess access;
    private final BusinessMetrics metrics;

    public PaymentService(JdbcClient jdbc, GroupAccess access, BusinessMetrics metrics) {
        this.jdbc = jdbc;
        this.access = access;
        this.metrics = metrics;
    }

    /**
     * Records a payment, or returns the existing one if this key was used before (NFR-09).
     *
     * @param idempotencyKey chosen by the client for one payment, and sent again with every retry
     * @throws ResourceNotFoundException if the round does not exist or the user is not in its group
     * @throws ConflictException if the key belongs to a payment with other details
     */
    @Transactional
    public PaymentResult pay(long roundId, String userEmail, UUID idempotencyKey, BigDecimal amount, String currency) {
        GroupMember member = access.requireRoundMember(roundId, userEmail);
        // If a simultaneous request is inserting the same key, this waits for it to finish.
        boolean created = jdbc.sql("""
                        INSERT INTO payment (user_id, round_id, idempotency_key, amount, currency, created_at, updated_at)
                        VALUES (?, ?, ?, ?, ?, now(), now())
                        ON CONFLICT (user_id, idempotency_key) DO NOTHING
                        """)
                .params(member.userId(), roundId, idempotencyKey, amount, currency)
                .update() == 1;
        if (created) {
            metrics.paid(amount, currency);
        }
        return jdbc.sql("""
                        SELECT id, amount, currency, created_at FROM payment
                        WHERE user_id = ? AND idempotency_key = ? AND round_id = ? AND amount = ? AND currency = ?
                        """)
                .params(member.userId(), idempotencyKey, roundId, amount, currency)
                .query((row, rowNumber) -> toResult(row, created))
                .optional()
                .orElseThrow(() -> new ConflictException("This payment was already made with other details"));
    }

    /**
     * Returns the user's own payments in the round, newest first.
     *
     * @throws ResourceNotFoundException if the round does not exist or the user is not in its group
     */
    public List<PaymentResult> list(long roundId, String userEmail) {
        GroupMember member = access.requireRoundMember(roundId, userEmail);
        return jdbc.sql("""
                        SELECT id, amount, currency, created_at FROM payment
                        WHERE user_id = ? AND round_id = ? ORDER BY id DESC
                        """)
                .params(member.userId(), roundId)
                .query((row, rowNumber) -> toResult(row, false))
                .list();
    }

    private static PaymentResult toResult(ResultSet row, boolean created) throws SQLException {
        return new PaymentResult(
                row.getLong("id"),
                row.getBigDecimal("amount"),
                row.getString("currency"),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                created);
    }
}
