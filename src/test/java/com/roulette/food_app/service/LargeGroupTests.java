package com.roulette.food_app.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.roulette.food_app.ApiIT;

/** The targets for a group of 200,000 members (UC-007, UC-016, UC-030; NFR-08). */
class LargeGroupTests extends ApiIT {

    private static final int MEMBERS = 200_000;

    @Autowired
    private NotificationService notificationService;

    @Test
    void groupOf200000MembersVotesClosesAndIsNotifiedInTime() {
        Team club = team42();
        long round = openRound(club);
        jdbc.sql("""
                        INSERT INTO app_user (name, email, password_hash, created_at, updated_at)
                        SELECT 'Fan', 'fan' || n || '@club.com', 'x', now(), now() FROM generate_series(3, ?) n
                        """).param(MEMBERS).update();
        jdbc.sql("""
                        INSERT INTO membership (group_id, user_id, created_at, updated_at)
                        SELECT ?, id, now(), now() FROM app_user WHERE name = 'Fan'
                        """).param(club.id()).update();
        jdbc.sql("""
                        INSERT INTO vote (round_id, user_id, restaurant_id, created_at, updated_at)
                        SELECT ?, id, CASE WHEN id % 5 < 3 THEN ? ELSE ? END, now(), now() FROM app_user WHERE name = 'Fan'
                        """)
                .params(round, club.restaurants().get(0), club.restaurants().get(1))
                .update();
        // Autovacuum would have done this long before a real group gets this large.
        jdbc.sql("ANALYZE").update();

        User priya = signup("Priya");
        Instant start = Instant.now();
        join(club.sam(), priya, club.id());
        ok(vote(priya, round, club.restaurants().get(0)));
        ok(get(priya, "/api/rounds/{id}", round));
        assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(1));

        start = Instant.now();
        Response closed = ok(close(club.sam(), round));
        Duration closing = Duration.between(start, Instant.now());
        assertThat(closed.body().at("/winner/name").asString()).isEqualTo("Mario's Pizzeria");
        assertThat(closing).isLessThan(Duration.ofMillis(200));

        start = Instant.now();
        notificationService.queueForClosedRounds();
        notificationService.sendDue();
        Duration notifying = Duration.between(start, Instant.now());
        System.out.printf("LargeGroupTests: closed in %d ms, notified in %d s%n", closing.toMillis(), notifying.toSeconds());
        assertThat(jdbc.sql("SELECT count(*) FROM notification WHERE status = 'SENT'").query(Long.class).single())
                .isEqualTo(MEMBERS + 1L);
        assertThat(notifying).isLessThan(Duration.ofMinutes(5));
    }
}
