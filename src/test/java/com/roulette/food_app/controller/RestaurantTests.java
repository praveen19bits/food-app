package com.roulette.food_app.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.TransactionTemplate;

import com.roulette.food_app.ApiIT;

class RestaurantTests extends ApiIT {

    @Autowired
    private TransactionTemplate transaction;

    private static Map<String, Object> udupi(int day) {
        return Map.of(
                "name", " Udupi Krishna Bhavan ",
                "cuisine", "South Indian",
                "rating", 4.4,
                "openingHours", List.of(
                        Map.of("dayOfWeek", day, "opensAt", "18:00", "closesAt", "22:00"),
                        Map.of("dayOfWeek", day, "opensAt", "07:00", "closesAt", "15:00"),
                        Map.of("dayOfWeek", day % 7 + 1, "opensAt", "09:00", "closesAt", "10:00")),
                "menu", List.of("Masala dosa", "Idli", "Meals thali"));
    }

    private static int today() {
        return Instant.now().atZone(ZoneId.of(morningZone())).getDayOfWeek().getValue();
    }

    @Test
    void addedRestaurantAppearsOnTheListWithItsDetails() {
        User sam = signup("Sam");
        User ben = signup("Ben");
        long group = createGroup(sam, "Team 42");
        join(sam, ben, group);

        Response added = post(sam, udupi(today()), "/api/groups/{id}/restaurants", group);

        assertThat(added.status()).isEqualTo(HttpStatus.CREATED);
        assertThat(get(ben, "/api/groups/{id}/restaurants", group).body().findValuesAsString("name"))
                .containsExactly("Udupi Krishna Bhavan");
        var details = ok(get(ben, "/api/groups/{id}/restaurants/details", group)).body().get(0);
        assertThat(details.get("name").asString()).isEqualTo("Udupi Krishna Bhavan");
        assertThat(details.get("cuisine").asString()).isEqualTo("South Indian");
        assertThat(details.get("rating").decimalValue()).isEqualByComparingTo("4.4");
        assertThat(details.get("menu").toString()).isEqualTo("[\"Masala dosa\",\"Idli\",\"Meals thali\"]");
        assertThat(details.get("openToday").toString())
                .isEqualTo("[{\"opensAt\":\"07:00\",\"closesAt\":\"15:00\"},{\"opensAt\":\"18:00\",\"closesAt\":\"22:00\"}]");
        assertThat(details.get("openingHours")).hasSize(3);
    }

    @Test
    void ownerEditsAndRemovesRestaurants() {
        Team team = team42();
        long marios = team.restaurants().get(0);

        ok(put(team.sam(), Map.of("name", "Mario's", "menu", List.of("Pasta")),
                "/api/groups/{g}/restaurants/{r}", team.id(), marios));
        assertThat(delete(team.sam(), "/api/groups/{g}/restaurants/{r}", team.id(), team.restaurants().get(1)).status())
                .isEqualTo(HttpStatus.NO_CONTENT);

        assertThat(get(team.ben(), "/api/groups/{id}/restaurants", team.id()).body().findValuesAsString("name"))
                .containsExactly("Mario's", "Udupi Krishna Bhavan");
        assertThat(get(team.ben(), "/api/groups/{id}/restaurants/details", team.id()).body().get(0).get("menu"))
                .hasSize(1);
    }

    @Test
    void changesApplyToFutureRoundsOnly() {
        Team team = team42();
        long round = openRound(team);

        ok(put(team.sam(), Map.of("name", "Renamed"), "/api/groups/{g}/restaurants/{r}", team.id(), team.restaurants().get(0)));
        ok(delete(team.sam(), "/api/groups/{g}/restaurants/{r}", team.id(), team.restaurants().get(1)));

        assertThat(get(team.ben(), "/api/rounds/{id}", round).body().get("options").findValuesAsString("name"))
                .containsExactlyElementsOf(RESTAURANTS);
        ok(vote(team.ben(), round, team.restaurants().get(1)));
        assertThat(ok(get(team.ben(), "/api/rounds/{id}/restaurants", round)).body()).hasSize(3);
    }

    @Test
    void onlyTheOwnerManagesTheList() {
        Team team = team42();
        User eve = signup("Eve");
        long marios = team.restaurants().get(0);
        Map<String, Object> body = Map.of("name", "Ben's Burgers");

        for (var userAndStatus : Map.of(team.ben(), HttpStatus.FORBIDDEN, eve, HttpStatus.NOT_FOUND).entrySet()) {
            User user = userAndStatus.getKey();
            assertThat(post(user, body, "/api/groups/{g}/restaurants", team.id()).status())
                    .isEqualTo(userAndStatus.getValue());
            assertThat(put(user, body, "/api/groups/{g}/restaurants/{r}", team.id(), marios).status())
                    .isEqualTo(userAndStatus.getValue());
            assertThat(delete(user, "/api/groups/{g}/restaurants/{r}", team.id(), marios).status())
                    .isEqualTo(userAndStatus.getValue());
        }
        assertThat(get(eve, "/api/groups/{g}/restaurants/details", team.id()).status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(get(team.sam(), "/api/groups/{g}/restaurants", team.id()).body().findValuesAsString("name"))
                .containsExactlyElementsOf(RESTAURANTS);
    }

    @Test
    void ownerCannotChangeAnotherGroupsRestaurant() {
        Team team = team42();
        User eve = signup("Eve");
        long evesGroup = createGroup(eve, "Eve's group");

        assertThat(put(eve, Map.of("name", "Hacked"), "/api/groups/{g}/restaurants/{r}", evesGroup, team.restaurants().get(0))
                        .status())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    static Stream<Arguments> invalidRestaurants() {
        Map<String, Object> monday = Map.of("dayOfWeek", 1, "opensAt", "09:00", "closesAt", "10:00");
        return Stream.of(
                Arguments.of(Map.of("cuisine", "Italian"), "Restaurant name is required"),
                Arguments.of(Map.of("name", "a".repeat(101)), "Restaurant name must be at most 100 characters"),
                Arguments.of(Map.of("name", "a\0b"), "Restaurant name must not contain control characters"),
                Arguments.of(Map.of("name", "A", "cuisine", "c".repeat(51)), "Cuisine must be at most 50 characters"),
                Arguments.of(Map.of("name", "A", "rating", 5.1), "Rating must be between 0 and 5, with at most one decimal"),
                Arguments.of(Map.of("name", "A", "rating", 4.25), "Rating must be between 0 and 5, with at most one decimal"),
                Arguments.of(Map.of("name", "A", "menu", List.of(" ")), "Menu items must not be blank"),
                Arguments.of(
                        Map.of("name", "A", "openingHours", List.of(Map.of("dayOfWeek", 8, "opensAt", "09:00", "closesAt", "10:00"))),
                        "Day of week must be between 1 (Monday) and 7 (Sunday)"),
                Arguments.of(
                        Map.of("name", "A", "openingHours", List.of(monday, monday)),
                        "Opening hours must not start twice at the same time"));
    }

    @ParameterizedTest
    @MethodSource("invalidRestaurants")
    void invalidRestaurantIsRejectedNamingTheProblem(Map<String, Object> body, String message) {
        User sam = signup("Sam");
        long group = createGroup(sam, "Team 42");

        Response rejected = post(sam, body, "/api/groups/{id}/restaurants", group);

        assertThat(rejected.status()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(rejected.detail()).isEqualTo(message);
        assertThat(get(sam, "/api/groups/{id}/restaurants", group).body()).isEmpty();
    }

    @Test
    void roundAndVotingWorkWhileDetailsAreUnavailable() {
        Team team = team42();
        long round = openRound(team);

        // Every read of the restaurant's details now hangs, as with a slow details service.
        transaction.executeWithoutResult(status -> {
            jdbc.sql("LOCK TABLE menu_item, opening_hours, restaurant IN ACCESS EXCLUSIVE MODE").update();

            Instant start = Instant.now();
            Response opened = ok(get(team.ben(), "/api/rounds/{id}", round));
            assertThat(opened.body().get("options").findValuesAsString("name")).containsExactlyElementsOf(RESTAURANTS);
            ok(vote(team.ben(), round, team.restaurants().get(0)));
            assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(1));

            Response details = get(team.ben(), "/api/rounds/{id}/restaurants", round);
            assertThat(details.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
            assertThat(details.detail()).isEqualTo("Details not available right now");
            assertThat(Duration.between(start, Instant.now())).isLessThan(Duration.ofSeconds(4));
        });

        assertThat(ok(get(team.ben(), "/api/rounds/{id}/restaurants", round)).body()).hasSize(3);
    }
}
