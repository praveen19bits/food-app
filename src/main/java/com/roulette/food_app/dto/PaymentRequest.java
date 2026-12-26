package com.roulette.food_app.dto;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Set;
import java.util.stream.Collectors;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** @param currency ISO 4217 code, e.g. {@code INR} */
public record PaymentRequest(
        @NotNull(message = "Amount is required")
                @Positive(message = "Amount must be greater than 0")
                @Digits(integer = 10, fraction = 2, message = "Amount must have at most 10 digits and 2 decimals")
                BigDecimal amount,
        @NotNull(message = "Currency is required") String currency) {

    private static final Set<String> KNOWN_CURRENCIES = Currency.getAvailableCurrencies().stream()
            .map(Currency::getCurrencyCode)
            .collect(Collectors.toUnmodifiableSet());

    @AssertTrue(message = "Currency must be a known code, such as INR")
    boolean isCurrencyKnown() {
        // A missing currency is already reported by @NotNull.
        return currency == null || KNOWN_CURRENCIES.contains(currency);
    }
}
