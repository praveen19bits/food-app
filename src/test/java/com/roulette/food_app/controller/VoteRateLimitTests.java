package com.roulette.food_app.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.roulette.food_app.ApiIT;

class VoteRateLimitTests extends ApiIT {

    @Test
    void burstOfTenIsAcceptedAndTheNextVoteIsToldToSlowDown() throws Exception {
        Team team = team42();
        long round = openRound(team);

        for (int i = 0; i < 10; i++) {
            ok(vote(team.ben(), round, team.restaurants().get(i % 3)));
        }
        Response limited = vote(team.ben(), round, team.restaurants().get(1));

        assertThat(limited.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(limited.detail()).isEqualTo("You're voting too fast, please slow down");
        assertThat(limited.headers().getFirst("Retry-After")).isEqualTo("1");
        assertThat(get(team.ben(), "/api/rounds/{id}", round).body().get("myVote").asLong())
                .isEqualTo(team.restaurants().get(0));

        Thread.sleep(1100);
        ok(vote(team.ben(), round, team.restaurants().get(1)));
    }

    @Test
    void floodGetsAboutOneVoteASecondAndNoAdvantage() {
        Team team = team42();
        long round = openRound(team);

        int accepted = 0;
        Instant start = Instant.now();
        while (Duration.between(start, Instant.now()).compareTo(Duration.ofSeconds(4)) < 0) {
            accepted += vote(team.ben(), round, team.restaurants().get(0)).status() == HttpStatus.OK ? 1 : 0;
        }

        assertThat(accepted).isBetween(13, 15);
        assertThat(ok(close(team.sam(), round)).body().at("/options/0/votes").asLong()).isEqualTo(1);
    }

    @Test
    void viewingIsNotLimitedAndDoesNotUseUpVotes() {
        Team team = team42();
        long round = openRound(team);
        for (int i = 0; i < 50; i++) {
            ok(get(team.ben(), "/api/rounds/{id}", round));
        }
        for (int i = 0; i < 10; i++) {
            ok(vote(team.ben(), round, team.restaurants().get(0)));
        }
        assertThat(vote(team.ben(), round, team.restaurants().get(0)).status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);

        ok(get(team.ben(), "/api/rounds/{id}", round));
        ok(get(team.ben(), "/api/rounds/{id}/restaurants", round));
        ok(get(team.ben(), "/api/groups/{id}", team.id()));
        ok(get(team.ben(), "/api/groups"));
    }

    @Test
    void othersVoteAtNormalSpeedDuringAFlood() throws Exception {
        Team team = team42();
        long round = openRound(team);
        AtomicBoolean flooding = new AtomicBoolean(true);

        List<Duration> latencies = new ArrayList<>();
        try (var threads = Executors.newFixedThreadPool(16)) {
            for (int i = 0; i < 16; i++) {
                threads.submit(() -> {
                    while (flooding.get()) {
                        vote(team.ben(), round, team.restaurants().get(0));
                    }
                });
            }
            try {
                Thread.sleep(500);
                for (int i = 0; i < 12; i++) {
                    Instant start = Instant.now();
                    ok(vote(team.sam(), round, team.restaurants().get(i % 3)));
                    latencies.add(Duration.between(start, Instant.now()));
                    Thread.sleep(400);
                }
            } finally {
                flooding.set(false);
            }
        }

        // NFR-01: 300 ms.
        assertThat(latencies).allSatisfy(latency -> assertThat(latency).isLessThan(Duration.ofMillis(300)));
    }
}
