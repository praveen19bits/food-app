package com.roulette.food_app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import com.roulette.food_app.ApiIT;

/** Runs the scheduled jobs for real; every other test keeps them off and calls them itself. */
@TestPropertySource(properties = "app.jobs.enabled=true")
@DirtiesContext // Stops the jobs, which would otherwise keep changing other tests' data.
class BackgroundJobsTests extends ApiIT {

    @Test
    void roundClosesByItselfAndMembersAreNotified() {
        Team team = team42();
        long round = openRound(team);
        ok(vote(team.ben(), round, team.restaurants().get(1)));

        letClosingTimePass(round);

        // Asks the database: reading the round over HTTP would close it as well.
        await().atMost(Duration.ofSeconds(5)).until(() -> jdbc.sql("SELECT status FROM lunch_round WHERE id = ?")
                .param(round)
                .query(String.class)
                .single()
                .equals("CLOSED"));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertThat(
                        get(team.sam(), "/api/notifications").body().findValuesAsString("message"))
                .containsExactly("Today's lunch: Sakura Kitchen"));
    }
}
