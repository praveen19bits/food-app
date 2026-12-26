package com.roulette.food_app.service;

import java.math.BigDecimal;
import java.util.Locale;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Counts what users achieve, as opposed to what servers do (UC-045).
 *
 * <p>Within a transaction, an event is counted once the transaction has committed, so that work
 * that was undone is not counted. Labels only have a few possible values: a user, group or
 * round as a label would create a time series for each of them.
 */
@Component
public class BusinessMetrics {

    /** What became of a vote. */
    public enum VoteOutcome {
        /** The member's first vote in the round. */
        FIRST,
        /** The member changed their mind. */
        CHANGED,
        /** The same vote again, such as a retry. */
        REPEATED,
        /** Too late: the round was closed. */
        ROUND_CLOSED,
        /** Too fast (BR-15). */
        RATE_LIMITED
    }

    /** How a round ended. */
    public enum RoundOutcome {
        WINNER,
        /** Several restaurants had the most votes, and the winner was drawn. */
        TIE,
        NO_VOTES
    }

    private static final String SIGNUPS = "food.app.signups";
    private static final String LOGINS = "food.app.logins";
    private static final String GROUPS = "food.app.groups.created";
    private static final String JOINS = "food.app.members.joined";
    private static final String ROUNDS_OPENED = "food.app.rounds.opened";
    private static final String ROUNDS_CLOSED = "food.app.rounds.closed";
    private static final String VOTES = "food.app.votes";
    private static final String PAYMENTS = "food.app.payments";
    private static final String PAYMENT_AMOUNT = "food.app.payments.amount";

    /** The one that the frontend preselects. */
    private static final String DEFAULT_CURRENCY = "INR";

    private final MeterRegistry meters;
    private final DistributionSummary votesPerRound;
    private final DistributionSummary photoSize;

    public BusinessMetrics(MeterRegistry meters) {
        this.meters = meters;
        this.votesPerRound = DistributionSummary.builder("food.app.round.votes")
                .description("Votes in a round when it closed")
                .register(meters);
        this.photoSize = DistributionSummary.builder("food.app.photos.uploaded")
                .description("Uploaded photos and their size")
                .baseUnit("bytes")
                .register(meters);

        // Prometheus sees an increase only between two values. A counter that first appears with
        // the value 1 would hide its first event, so all of them start at 0.
        for (String name : new String[] {SIGNUPS, GROUPS, JOINS, ROUNDS_OPENED}) {
            meters.counter(name);
        }
        meters.counter(LOGINS, "outcome", "success");
        meters.counter(LOGINS, "outcome", "failed");
        for (VoteOutcome outcome : VoteOutcome.values()) {
            meters.counter(VOTES, "outcome", label(outcome));
        }
        for (RoundOutcome outcome : RoundOutcome.values()) {
            meters.counter(ROUNDS_CLOSED, "outcome", label(outcome));
        }
        meters.counter(PAYMENTS, "currency", DEFAULT_CURRENCY);
        meters.counter(PAYMENT_AMOUNT, "currency", DEFAULT_CURRENCY);
    }

    public void signedUp() {
        count(SIGNUPS);
    }

    public void loginSucceeded() {
        count(LOGINS, "outcome", "success");
    }

    public void loginFailed() {
        count(LOGINS, "outcome", "failed");
    }

    public void groupCreated() {
        count(GROUPS);
    }

    public void memberJoined() {
        count(JOINS);
    }

    public void roundOpened() {
        count(ROUNDS_OPENED);
    }

    public void roundClosed(RoundOutcome outcome, long votes) {
        count(ROUNDS_CLOSED, "outcome", label(outcome));
        afterCommit(() -> votesPerRound.record(votes));
    }

    public void voted(VoteOutcome outcome) {
        count(VOTES, "outcome", label(outcome));
    }

    /** @param currency a known ISO 4217 code, which keeps the number of time series small */
    public void paid(BigDecimal amount, String currency) {
        count(PAYMENTS, "currency", currency);
        afterCommit(() -> meters.counter(PAYMENT_AMOUNT, "currency", currency).increment(amount.doubleValue()));
    }

    public void photoUploaded(long bytes) {
        afterCommit(() -> photoSize.record(bytes));
    }

    private void count(String name, String... tags) {
        afterCommit(() -> meters.counter(name, tags).increment());
    }

    private static String label(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    private static void afterCommit(Runnable measurement) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            measurement.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                measurement.run();
            }
        });
    }
}
