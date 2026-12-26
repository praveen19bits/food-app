package com.roulette.food_app.entity;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.persistence.CheckConstraint;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

/**
 * A completed simulated payment, stored in {@code payment} (UC-038).
 *
 * <p>The unique key on the user and the client's idempotency key guarantees that a retried
 * request is not charged again (UC-039). There is no status: a simulated payment that is
 * recorded has succeeded.
 *
 * <p>Defines the table only. {@code PaymentService} writes it with SQL, because the insert
 * has to tolerate a row with the same key.
 */
@Entity
@Table(
        name = "payment",
        uniqueConstraints =
                @UniqueConstraint(name = "uk_payment_user_key", columnNames = {"user_id", "idempotency_key"}),
        check = @CheckConstraint(name = "ck_payment_amount", constraint = "amount > 0"))
public class PaymentEntity extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, foreignKey = @ForeignKey(name = "fk_payment_user"))
    private UserEntity user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "round_id", nullable = false, foreignKey = @ForeignKey(name = "fk_payment_round"))
    private RoundEntity round;

    @Column(name = "idempotency_key", nullable = false)
    private UUID idempotencyKey;

    @Column(name = "amount", precision = 12, scale = 2, nullable = false)
    private BigDecimal amount;

    @Column(name = "currency", length = 3, nullable = false)
    private String currency;

    protected PaymentEntity() {
    }
}
