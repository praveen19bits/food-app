package com.roulette.food_app.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;

import com.roulette.food_app.ApiIT;

class PaymentTests extends ApiIT {

    private Response pay(User user, long round, Object key, Object amount, String currency) {
        return send(
                HttpMethod.POST,
                user,
                Map.of("amount", amount, "currency", currency),
                key == null ? Map.of() : Map.of("Idempotency-Key", key.toString()),
                "/api/rounds/{id}/payments",
                round);
    }

    private long payments() {
        return jdbc.sql("SELECT count(*) FROM payment").query(Long.class).single();
    }

    @Test
    void paymentIsRecordedAndShownToThePayerOnly() {
        Team team = team42();
        long round = openRound(team);

        Response paid = pay(team.ben(), round, UUID.randomUUID(), 250.50, "INR");

        assertThat(paid.status()).isEqualTo(HttpStatus.CREATED);
        assertThat(paid.body().get("amount").decimalValue()).isEqualByComparingTo("250.50");
        assertThat(paid.body().get("currency").asString()).isEqualTo("INR");
        assertThat(ok(get(team.ben(), "/api/rounds/{id}/payments", round)).body()).hasSize(1);
        assertThat(ok(get(team.sam(), "/api/rounds/{id}/payments", round)).body()).isEmpty();
    }

    @Test
    void retryIsNotChargedAgain() {
        Team team = team42();
        long round = openRound(team);
        UUID key = UUID.randomUUID();

        Response first = pay(team.ben(), round, key, 250, "INR");
        Response retry = pay(team.ben(), round, key, 250, "INR");

        assertThat(retry.status()).isEqualTo(HttpStatus.OK);
        assertThat(retry.body().get("id")).isEqualTo(first.body().get("id"));
        assertThat(payments()).isEqualTo(1);
        ok(pay(team.ben(), round, UUID.randomUUID(), 250, "INR"));
        assertThat(payments()).isEqualTo(2);
    }

    @Test
    void simultaneousRetriesAreChargedOnce() throws Exception {
        Team team = team42();
        long round = openRound(team);
        UUID key = UUID.randomUUID();
        Callable<Response> pay = () -> pay(team.ben(), round, key, 250, "INR");

        try (var threads = Executors.newFixedThreadPool(6)) {
            var results = threads.invokeAll(List.of(pay, pay, pay, pay, pay, pay)).stream().map(f -> f.resultNow()).toList();
            assertThat(results).allMatch(result -> result.status().is2xxSuccessful());
            assertThat(results).filteredOn(result -> result.status() == HttpStatus.CREATED).hasSize(1);
        }
        assertThat(payments()).isEqualTo(1);
    }

    @Test
    void keyCannotBeReusedForAnotherPayment() {
        Team team = team42();
        long round = openRound(team);
        UUID key = UUID.randomUUID();
        ok(pay(team.ben(), round, key, 250, "INR"));

        assertThat(pay(team.ben(), round, key, 300, "INR").status()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(payments()).isEqualTo(1);
        // Keys belong to a user, so somebody else's key is not taken.
        ok(pay(team.sam(), round, key, 300, "INR"));
    }

    static Stream<Arguments> invalidPayments() {
        return Stream.of(
                Arguments.of(0, "INR", "Amount must be greater than 0"),
                Arguments.of(-5, "INR", "Amount must be greater than 0"),
                Arguments.of(1.005, "INR", "Amount must have at most 10 digits and 2 decimals"),
                Arguments.of(5, "XXQ", "Currency must be a known code, such as INR"));
    }

    @ParameterizedTest
    @MethodSource("invalidPayments")
    void invalidPaymentIsRejectedNamingTheProblem(Object amount, String currency, String message) {
        Team team = team42();
        long round = openRound(team);

        Response rejected = pay(team.ben(), round, UUID.randomUUID(), amount, currency);

        assertThat(rejected.status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rejected.detail()).isEqualTo(message);
        assertThat(payments()).isZero();
    }

    @Test
    void keyIsRequiredAndMustBeAUuid() {
        Team team = team42();
        long round = openRound(team);

        assertThat(pay(team.ben(), round, null, 5, "INR").status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(pay(team.ben(), round, "abc", 5, "INR").status()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void outsiderCannotPay() {
        Team team = team42();
        long round = openRound(team);

        assertThat(pay(signup("Eve"), round, UUID.randomUUID(), 5, "INR").status()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
