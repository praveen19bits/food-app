package com.roulette.food_app.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;

import com.roulette.food_app.ApiIT;

import io.micrometer.core.instrument.MeterRegistry;

/** Counters only grow and are shared by all tests, so these compare before and after (UC-045). */
class BusinessMetricsTests extends ApiIT {

    @Autowired
    private MeterRegistry meters;

    @Autowired
    private BusinessMetrics metrics;

    @Autowired
    private BacklogMetrics backlog;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private TransactionTemplate transaction;

    private double count(String name, String... tags) {
        return meters.get(name).tags(tags).counter().count();
    }

    private double gauge(String name) {
        return meters.get(name).gauge().value();
    }

    @Test
    void signupsGroupsAndNewMembersAreCounted() {
        double signups = count("food.app.signups");
        double groups = count("food.app.groups.created");
        double joins = count("food.app.members.joined");

        Team team = team42();
        join(team.sam(), team.ben(), team.id()); // already a member

        assertThat(count("food.app.signups") - signups).isEqualTo(2);
        assertThat(count("food.app.groups.created") - groups).isEqualTo(1);
        assertThat(count("food.app.members.joined") - joins).isEqualTo(1);
    }

    @Test
    void loginsAreCountedByOutcome() {
        User sam = signup("Sam");
        double successes = count("food.app.logins", "outcome", "success");
        double failures = count("food.app.logins", "outcome", "failed");

        ok(post(null, Map.of("email", sam.email(), "password", "Password123"), "/api/auth/login"));
        post(null, Map.of("email", sam.email(), "password", "Password124"), "/api/auth/login");

        assertThat(count("food.app.logins", "outcome", "success") - successes).isEqualTo(1);
        assertThat(count("food.app.logins", "outcome", "failed") - failures).isEqualTo(1);
    }

    @Test
    void votesAreCountedByWhatBecameOfThem() {
        Team team = team42();
        long round = openRound(team);
        double first = count("food.app.votes", "outcome", "first");
        double changed = count("food.app.votes", "outcome", "changed");
        double repeated = count("food.app.votes", "outcome", "repeated");
        double closed = count("food.app.votes", "outcome", "round_closed");

        ok(vote(team.ben(), round, team.restaurants().get(0)));
        ok(vote(team.ben(), round, team.restaurants().get(1)));
        ok(vote(team.ben(), round, team.restaurants().get(1)));
        ok(close(team.sam(), round));
        ok(vote(team.ben(), round, team.restaurants().get(1))); // a late retry of a vote that counted
        assertThat(vote(team.sam(), round, team.restaurants().get(0)).status()).isEqualTo(HttpStatus.CONFLICT);

        assertThat(count("food.app.votes", "outcome", "first") - first).isEqualTo(1);
        assertThat(count("food.app.votes", "outcome", "changed") - changed).isEqualTo(1);
        assertThat(count("food.app.votes", "outcome", "repeated") - repeated).isEqualTo(2);
        assertThat(count("food.app.votes", "outcome", "round_closed") - closed).isEqualTo(1);
    }

    @Test
    void roundIsCountedOnceHoweverOftenItIsClosed() {
        Team team = team42();
        double opened = count("food.app.rounds.opened");
        double ties = count("food.app.rounds.closed", "outcome", "tie");
        double votes = meters.get("food.app.round.votes").summary().totalAmount();

        long round = openRound(team);
        ok(vote(team.ben(), round, team.restaurants().get(0)));
        ok(vote(team.sam(), round, team.restaurants().get(1)));
        ok(close(team.sam(), round));
        ok(close(team.sam(), round));

        assertThat(count("food.app.rounds.opened") - opened).isEqualTo(1);
        assertThat(count("food.app.rounds.closed", "outcome", "tie") - ties).isEqualTo(1);
        assertThat(meters.get("food.app.round.votes").summary().totalAmount() - votes).isEqualTo(2);
    }

    @Test
    void retriedPaymentIsCountedOnce() {
        Team team = team42();
        long round = openRound(team);
        double payments = count("food.app.payments", "currency", "INR");
        double amount = count("food.app.payments.amount", "currency", "INR");
        Map<String, String> key = Map.of("Idempotency-Key", UUID.randomUUID().toString());
        Map<String, Object> payment = Map.of("amount", 249.5, "currency", "INR");

        ok(send(HttpMethod.POST, team.ben(), payment, key, "/api/rounds/{id}/payments", round));
        ok(send(HttpMethod.POST, team.ben(), payment, key, "/api/rounds/{id}/payments", round));

        assertThat(count("food.app.payments", "currency", "INR") - payments).isEqualTo(1);
        assertThat(count("food.app.payments.amount", "currency", "INR") - amount).isEqualTo(249.5);
    }

    @Test
    void workThatIsUndoneIsNotCounted() {
        double groups = count("food.app.groups.created");

        transaction.executeWithoutResult(status -> {
            metrics.groupCreated();
            status.setRollbackOnly();
        });
        assertThat(count("food.app.groups.created")).isEqualTo(groups);

        transaction.executeWithoutResult(status -> metrics.groupCreated());
        assertThat(count("food.app.groups.created") - groups).isEqualTo(1);
    }

    @Test
    void backlogShowsWhatIsWaitingUntilItIsDone() {
        Team team = team42();
        long round = openRound(team);
        backlog.measure();
        assertThat(gauge("food.app.rounds.open")).isEqualTo(1);
        assertThat(gauge("food.app.notifications.pending")).isZero();

        ok(close(team.sam(), round));
        notificationService.queueForClosedRounds();
        jdbc.sql("UPDATE notification SET next_attempt_at = now() - interval '30 seconds'").update();
        backlog.measure();
        assertThat(gauge("food.app.rounds.open")).isZero();
        assertThat(gauge("food.app.notifications.pending")).isEqualTo(2);
        assertThat(gauge("food.app.notifications.overdue")).isBetween(30.0, 40.0);

        long delivered = meters.get("food.app.notifications.delay").timer().count();
        notificationService.sendDue();
        backlog.measure();
        assertThat(gauge("food.app.notifications.pending")).isZero();
        assertThat(gauge("food.app.notifications.overdue")).isZero();
        assertThat(meters.get("food.app.notifications.delay").timer().count() - delivered).isEqualTo(2);
    }
}
