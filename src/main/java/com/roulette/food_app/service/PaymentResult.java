package com.roulette.food_app.service;

import java.math.BigDecimal;
import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnore;

/** @param created {@code false} if the payment had already been made by an earlier request */
public record PaymentResult(
        long id, BigDecimal amount, String currency, Instant paidAt, @JsonIgnore boolean created) {
}
