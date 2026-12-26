package com.roulette.food_app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.roulette.food_app.ApiIT;

class VoteTests extends ApiIT {

    private List<Long> counts(User user, long round) {
        return ok(get(user, "/api/rounds/{id}", round))
                .body()
                .get("options")
                .valueStream()
                .map(option -> option.get("votes").asLong())
                .toList();
    }

    private void awaitCounts(User user, long round, Long... expected) {
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(counts(user, round)).containsExactly(expected));
    }

    @Test
    void voteIsRecordedAndShownToTheVoterAtOnce() {
        Team team = team42();
        long round = openRound(team);
        assertThat(get(team.ben(), "/api/rounds/{id}", round).body().get("myVote").isNull()).isTrue();

        var voted = ok(vote(team.ben(), round, team.restaurants().get(0))).body();

        assertThat(voted.get("restaurantId").asLong()).isEqualTo(team.restaurants().get(0));
        assertThat(voted.get("name").asString()).isEqualTo("Mario's Pizzeria");
        // Directly after voting, although the counts may still be a second old.
        assertThat(get(team.ben(), "/api/rounds/{id}", round).body().get("myVote").asLong())
                .isEqualTo(team.restaurants().get(0));
        assertThat(get(team.sam(), "/api/rounds/{id}", round).body().get("myVote").isNull()).isTrue();
        awaitCounts(team.sam(), round, 1L, 0L, 0L);
    }

    @Test
    void changedVoteMovesFromOneRestaurantToTheOther() {
        Team team = team42();
        long round = openRound(team);
        ok(vote(team.sam(), round, team.restaurants().get(0)));
        ok(vote(team.ben(), round, team.restaurants().get(0)));
        awaitCounts(team.sam(), round, 2L, 0L, 0L);

        ok(vote(team.ben(), round, team.restaurants().get(1)));

        assertThat(get(team.ben(), "/api/rounds/{id}", round).body().get("myVote").asLong())
                .isEqualTo(team.restaurants().get(1));
        awaitCounts(team.sam(), round, 1L, 1L, 0L);
    }

    @Test
    void onlyTheFinalChoiceCounts() {
        Team team = team42();
        long round = openRound(team);
        for (int choice : new int[] {0, 1, 2, 0}) {
            ok(vote(team.ben(), round, team.restaurants().get(choice)));
        }

        var closed = ok(close(team.sam(), round)).body();

        assertThat(closed.at("/winner/name").asString()).isEqualTo("Mario's Pizzeria");
        assertThat(counts(team.ben(), round)).containsExactly(1L, 0L, 0L);
    }

    @Test
    void simultaneousVotesOfOneMemberCountOnce() throws Exception {
        Team team = team42();
        long round = openRound(team);
        List<Callable<HttpStatus>> taps = IntStream.range(0, 9)
                .<Callable<HttpStatus>>mapToObj(i -> () -> HttpStatus.valueOf(
                        vote(team.ben(), round, team.restaurants().get(i % 3)).status().value()))
                .toList();

        try (var threads = Executors.newFixedThreadPool(9)) {
            assertThat(threads.invokeAll(taps)).allSatisfy(tap -> assertThat(tap.get()).isEqualTo(HttpStatus.OK));
        }

        ok(close(team.sam(), round));
        assertThat(counts(team.sam(), round).stream().mapToLong(Long::longValue).sum()).isEqualTo(1);
    }

    @Test
    void restaurantThatIsNotInTheRoundIsRejected() {
        Team team = team42();
        long round = openRound(team);
        long late = addRestaurant(team.sam(), team.id(), "Added later");

        Response rejected = vote(team.ben(), round, late);

        assertThat(rejected.status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rejected.detail()).isEqualTo("This restaurant is not part of the round");
        assertThat(put(team.ben(), Map.of(), "/api/rounds/{id}/vote", round).status()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void lateVoteIsRejectedNamingTheTimeAndWinner() {
        Team team = team42();
        long round = openRound(team);
        ok(vote(team.sam(), round, team.restaurants().get(1)));
        ok(vote(team.ben(), round, team.restaurants().get(1)));
        letClosingTimePass(round);

        Response rejected = vote(team.ben(), round, team.restaurants().get(0));

        assertThat(rejected.status()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(rejected.detail()).matches("Voting closed at \\d\\d:\\d\\d\\. Winner: Sakura Kitchen");
        assertThat(get(team.ben(), "/api/rounds/{id}", round).body().get("myVote").asLong())
                .isEqualTo(team.restaurants().get(1));
    }

    @Test
    void lateVoteInAnUndecidedRoundIsToldSo() {
        Team team = team42();
        long round = openRound(team);
        ok(close(team.sam(), round));

        assertThat(vote(team.ben(), round, team.restaurants().get(0)).detail())
                .matches("Voting closed at \\d\\d:\\d\\d\\. No decision today");
    }

    @Test
    void retryAfterTheCloseOfAVoteThatCountedIsConfirmed() {
        Team team = team42();
        long round = openRound(team);
        ok(vote(team.ben(), round, team.restaurants().get(0)));
        ok(close(team.sam(), round));

        Response retried = ok(vote(team.ben(), round, team.restaurants().get(0)));

        assertThat(retried.body().get("name").asString()).isEqualTo("Mario's Pizzeria");
        assertThat(counts(team.ben(), round)).containsExactly(1L, 0L, 0L);
    }

    @Test
    void votesRacingWithTheCloseAreEitherCountedOrRejected() throws Exception {
        Team team = team42();
        long round = openRound(team);
        // A direct insert is the fastest way to a group that is large enough for a race.
        List<User> members = IntStream.range(0, 24).mapToObj(i -> signup("Member" + i)).toList();
        jdbc.sql("""
                        INSERT INTO membership (group_id, user_id, created_at, updated_at)
                        SELECT ?, id, now(), now() FROM app_user WHERE name LIKE 'Member%'
                        """).param(team.id()).update();

        long accepted;
        try (var threads = Executors.newFixedThreadPool(25)) {
            var votes = members.stream()
                    .map(member -> threads.submit(() -> vote(member, round, team.restaurants().get(0)).status()))
                    .toList();
            Thread.sleep(15);
            var closed = threads.submit(() -> close(team.sam(), round));
            assertThat(closed.get().status()).isEqualTo(HttpStatus.OK);
            accepted = 0;
            for (var vote : votes) {
                assertThat(vote.get()).isIn(HttpStatus.OK, HttpStatus.CONFLICT);
                accepted += vote.get() == HttpStatus.OK ? 1 : 0;
            }
        }

        var result = get(team.sam(), "/api/rounds/{id}", round).body();
        assertThat(result.at("/options/0/votes").asLong()).isEqualTo(accepted);
        assertThat(result.get("winner").isNull()).isEqualTo(accepted == 0);
    }

    @Test
    void resultsNeverRevealWhoVoted() {
        Team team = team42();
        long round = openRound(team);
        ok(vote(team.ben(), round, team.restaurants().get(0)));

        var open = ok(get(team.sam(), "/api/rounds/{id}", round)).body();
        ok(close(team.sam(), round));
        var closed = ok(get(team.sam(), "/api/rounds/{id}", round)).body();

        for (var seen : List.of(open, closed)) {
            assertThat(seen.propertyNames())
                    .containsExactlyInAnyOrder(
                            "id", "groupId", "groupName", "owner", "timeZone", "title", "date", "status", "closesAt",
                            "closedAt", "options", "myVote", "winner", "tied");
            assertThat(seen.at("/options/0").propertyNames()).containsExactlyInAnyOrder("restaurantId", "name", "votes");
            assertThat(seen.toString()).doesNotContainIgnoringCase("ben");
        }
    }
}
