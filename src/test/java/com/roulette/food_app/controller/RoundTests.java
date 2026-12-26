package com.roulette.food_app.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.roulette.food_app.ApiIT;

class RoundTests extends ApiIT {

    private final ZoneId zone = ZoneId.of(morningZone());

    private Instant todayAt(String time) {
        return LocalDate.now(zone).atTime(LocalTime.parse(time)).atZone(zone).toInstant();
    }

    @Test
    void roundOpensWithTheGroupsRestaurantsAndClosesAt1215ByDefault() {
        Team team = team42();

        Response opened = post(team.sam(), Map.of(), "/api/groups/{id}/rounds", team.id());

        assertThat(opened.status()).isEqualTo(HttpStatus.CREATED);
        var round = opened.body();
        assertThat(round.get("status").asString()).isEqualTo("OPEN");
        assertThat(Instant.parse(round.get("closesAt").asString())).isEqualTo(todayAt("12:15"));
        assertThat(round.get("timeZone").asString()).isEqualTo(zone.getId());
        assertThat(round.get("options").findValuesAsString("name")).containsExactlyElementsOf(RESTAURANTS);
        assertThat(round.get("winner").isNull()).isTrue();
        assertThat(get(team.ben(), "/api/groups/{id}", team.id()).body().at("/todaysRound/id").asLong())
                .isEqualTo(round.get("id").asLong());
    }

    @Test
    void ownerChoosesTheClosingTimeAndTitle() {
        Team team = team42();

        Response opened = ok(post(
                team.sam(),
                Map.of("closingTime", "13:00", "title", "What should I eat today?"),
                "/api/groups/{id}/rounds",
                team.id()));

        assertThat(Instant.parse(opened.body().get("closesAt").asString())).isEqualTo(todayAt("13:00"));
        assertThat(opened.body().get("title").asString()).isEqualTo("What should I eat today?");
    }

    @Test
    void closingTimeThatHasPassedIsRejected() {
        Team team = team42();

        Response rejected = post(team.sam(), Map.of("closingTime", "07:00"), "/api/groups/{id}/rounds", team.id());

        assertThat(rejected.status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rejected.detail()).isEqualTo("Closing time 07:00 has already passed today");
    }

    @Test
    void secondRoundOnTheSameDayIsRejectedForEveryone() {
        Team team = team42();
        long round = openRound(team);

        Response rejected = post(team.sam(), Map.of(), "/api/groups/{id}/rounds", team.id());
        assertThat(rejected.status()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(rejected.detail()).isEqualTo("This group already had its round today");
        assertThat(post(team.ben(), Map.of(), "/api/groups/{id}/rounds", team.id()).status())
                .isEqualTo(HttpStatus.FORBIDDEN);

        ok(close(team.sam(), round));
        assertThat(post(team.sam(), Map.of(), "/api/groups/{id}/rounds", team.id()).status())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void simultaneousStartsOpenOneRound() throws Exception {
        Team team = team42();
        Callable<HttpStatus> open = () -> HttpStatus.valueOf(
                post(team.sam(), Map.of(), "/api/groups/{id}/rounds", team.id()).status().value());

        try (var threads = Executors.newFixedThreadPool(4)) {
            var results = threads.invokeAll(List.of(open, open, open, open)).stream().map(future -> future.resultNow());
            assertThat(results).containsExactlyInAnyOrder(
                    HttpStatus.CREATED, HttpStatus.CONFLICT, HttpStatus.CONFLICT, HttpStatus.CONFLICT);
        }
    }

    @Test
    void onlyTheOwnerOpensARound() {
        Team team = team42();

        assertThat(post(team.ben(), Map.of(), "/api/groups/{id}/rounds", team.id()).status())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(post(signup("Eve"), Map.of(), "/api/groups/{id}/rounds", team.id()).status())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void roundNeedsARestaurant() {
        User sam = signup("Sam");
        long group = createGroup(sam, "Team 42");

        Response rejected = post(sam, Map.of(), "/api/groups/{id}/rounds", group);

        assertThat(rejected.status()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(rejected.detail()).isEqualTo("Add a restaurant before starting a round");
    }

    @Test
    void outsiderCannotSeeOrCloseARound() {
        Team team = team42();
        long round = openRound(team);
        User eve = signup("Eve");

        assertThat(get(eve, "/api/rounds/{id}", round).status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(get(eve, "/api/rounds/{id}/restaurants", round).status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(get(eve, "/api/groups/{id}/rounds", team.id()).status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(close(eve, round).status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(vote(eve, round, team.restaurants().get(0)).status()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void ownerClosesEarlyAndTheMostVotedRestaurantWins() {
        Team team = team42();
        User priya = signup("Priya");
        join(team.sam(), priya, team.id());
        long round = openRound(team);
        ok(vote(team.sam(), round, team.restaurants().get(1)));
        ok(vote(team.ben(), round, team.restaurants().get(1)));
        ok(vote(priya, round, team.restaurants().get(0)));

        var closed = ok(close(team.sam(), round)).body();

        assertThat(closed.get("status").asString()).isEqualTo("CLOSED");
        assertThat(closed.at("/winner/name").asString()).isEqualTo("Sakura Kitchen");
        assertThat(closed.get("tied")).isEmpty();
        assertThat(closed.get("options").findValuesAsString("votes")).containsExactly("1", "2", "0");
        assertThat(Instant.parse(closed.get("closedAt").asString())).isBefore(todayAt("12:15"));
        assertThat(get(team.ben(), "/api/rounds/{id}", round).body().at("/winner/name").asString())
                .isEqualTo("Sakura Kitchen");
    }

    @Test
    void closingTwiceKeepsTheResult() {
        Team team = team42();
        long round = openRound(team);
        ok(vote(team.sam(), round, team.restaurants().get(0)));
        ok(vote(team.ben(), round, team.restaurants().get(1)));

        var first = ok(close(team.sam(), round)).body();
        for (int i = 0; i < 5; i++) {
            assertThat(ok(close(team.sam(), round)).body().get("winner")).isEqualTo(first.get("winner"));
        }
    }

    @Test
    void memberCannotCloseTheRound() {
        Team team = team42();
        long round = openRound(team);

        assertThat(close(team.ben(), round).status()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(get(team.ben(), "/api/rounds/{id}", round).body().get("status").asString()).isEqualTo("OPEN");
    }

    @Test
    void roundIsClosedOnceItsTimeHasPassed() {
        Team team = team42();
        long round = openRound(team);
        ok(vote(team.ben(), round, team.restaurants().get(2)));
        letClosingTimePass(round);

        var seen = ok(get(team.ben(), "/api/rounds/{id}", round)).body();

        assertThat(seen.get("status").asString()).isEqualTo("CLOSED");
        assertThat(seen.at("/winner/name").asString()).isEqualTo("Udupi Krishna Bhavan");
        // The time shown to members is the announced closing time, not when it was noticed.
        assertThat(seen.get("closedAt")).isEqualTo(seen.get("closesAt"));
    }

    @Test
    void tieIsReportedAndWonByOneOfTheTiedRestaurants() {
        Team team = team42();
        long round = openRound(team);
        ok(vote(team.sam(), round, team.restaurants().get(0)));
        ok(vote(team.ben(), round, team.restaurants().get(1)));

        var closed = ok(close(team.sam(), round)).body();

        assertThat(closed.get("tied").valueStream().map(id -> id.asLong()))
                .containsExactlyInAnyOrder(team.restaurants().get(0), team.restaurants().get(1));
        assertThat(closed.at("/winner/restaurantId").asLong())
                .isIn(team.restaurants().get(0), team.restaurants().get(1));
    }

    @Test
    void tieIsNotAlwaysWonByTheSameRestaurant() {
        Team team = team42();
        long round = openRound(team);
        ok(vote(team.sam(), round, team.restaurants().get(0)));
        ok(vote(team.ben(), round, team.restaurants().get(1)));

        Set<Long> winners = new HashSet<>();
        // The chance of 40 equal picks is 1 in 2^39.
        for (int i = 0; i < 40; i++) {
            winners.add(ok(close(team.sam(), round)).body().at("/winner/restaurantId").asLong());
            jdbc.sql("UPDATE lunch_round SET status = 'OPEN', closed_at = NULL, winner_restaurant_id = NULL,"
                            + " notifications_queued_at = NULL WHERE id = ?")
                    .param(round)
                    .update();
        }

        assertThat(winners).containsExactlyInAnyOrder(team.restaurants().get(0), team.restaurants().get(1));
    }

    @Test
    void roundWithoutVotesEndsWithoutAWinner() {
        Team team = team42();
        long round = openRound(team);

        var closed = ok(close(team.sam(), round)).body();

        assertThat(closed.get("status").asString()).isEqualTo("CLOSED");
        assertThat(closed.get("winner").isNull()).isTrue();
        assertThat(closed.get("tied")).isEmpty();
    }

    @Test
    void historyShowsClosedRoundsNewestFirst() {
        Team team = team42();
        assertThat(ok(get(team.ben(), "/api/groups/{id}/rounds", team.id())).body().get("rounds")).isEmpty();

        long won = openRound(team);
        ok(vote(team.ben(), won, team.restaurants().get(1)));
        ok(close(team.sam(), won));
        backdate(won, 1);
        long undecided = openRound(team);
        ok(close(team.sam(), undecided));
        backdate(undecided, 2);
        openRound(team);

        // A later change of the name does not rewrite the past.
        ok(put(team.sam(), Map.of("name", "New name"), "/api/groups/{g}/restaurants/{r}", team.id(), team.restaurants().get(1)));

        var rounds = ok(get(team.ben(), "/api/groups/{id}/rounds", team.id())).body().get("rounds");
        assertThat(rounds).hasSize(2);
        assertThat(rounds.at("/0/date").asString()).isEqualTo(LocalDate.now(zone).minusDays(1).toString());
        assertThat(rounds.at("/0/winner").asString()).isEqualTo("Sakura Kitchen");
        assertThat(rounds.at("/1/winner").isNull()).isTrue();
    }

    @Test
    void longHistoryIsReadPageByPage() {
        Team team = team42();
        jdbc.sql("""
                        INSERT INTO lunch_round (group_id, round_date, closes_at, status, closed_at, created_at, updated_at)
                        SELECT ?, current_date - n, now(), 'CLOSED', now(), now(), now() FROM generate_series(10, 34) n
                        """).param(team.id()).update();

        var first = ok(get(team.ben(), "/api/groups/{id}/rounds", team.id())).body();
        var second = ok(get(team.ben(), "/api/groups/{id}/rounds?before={date}", team.id(), first.get("nextBefore").asString()))
                .body();

        assertThat(first.get("rounds")).hasSize(20);
        assertThat(second.get("rounds")).hasSize(5);
        assertThat(second.get("nextBefore").isNull()).isTrue();
    }

    private void backdate(long round, int days) {
        jdbc.sql("UPDATE lunch_round SET round_date = round_date - ? WHERE id = ?")
                .params(days, round)
                .update();
    }
}
