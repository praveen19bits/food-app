package com.roulette.food_app.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.roulette.food_app.ApiIT;

class MyGroupsTests extends ApiIT {

    @Test
    void listsEveryGroupTheUserOwnsOrJoinedAndNoOther() {
        User ben = signup("Ben");
        User meera = signup("Meera");
        long own = createGroup(ben, "Ben's group");
        long joined = createGroup(meera, "Meera's Lunch Club");
        createGroup(meera, "Private");
        join(meera, ben, joined);

        var groups = ok(get(ben, "/api/groups")).body();

        assertThat(groups).hasSize(2);
        assertThat(groups.findValues("id")).extracting(id -> id.asLong()).containsExactlyInAnyOrder(own, joined);
        assertThat(groups.findValues("owner")).extracting(owner -> owner.asBoolean()).containsExactlyInAnyOrder(true, false);
    }

    @Test
    void listIsEmptyForAUserWithoutGroups() {
        assertThat(ok(get(signup("Ben"), "/api/groups")).body()).isEmpty();
    }

    @Test
    void listRequiresALogin() {
        assertThat(get(null, "/api/groups").status()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void showsTheClosingTimeOfAnOpenRound() {
        Team team = team42();
        long round = openRound(team);

        var group = ok(get(team.ben(), "/api/groups")).body().get(0);

        assertThat(group.at("/openRound/id").asLong()).isEqualTo(round);
        assertThat(Instant.parse(group.at("/openRound/closesAt").asString())).isAfter(Instant.now());
    }

    @Test
    void showsNoRoundBeforeItOpensOrAfterItCloses() {
        Team team = team42();
        assertThat(get(team.ben(), "/api/groups").body().get(0).get("openRound").isNull()).isTrue();

        long round = openRound(team);
        ok(close(team.sam(), round));

        assertThat(get(team.ben(), "/api/groups").body().get(0).get("openRound").isNull()).isTrue();
    }

    @Test
    void roundWhoseTimeHasPassedIsNotShownAsOpen() {
        Team team = team42();
        letClosingTimePass(openRound(team));

        assertThat(get(team.ben(), "/api/groups").body().get(0).get("openRound").isNull()).isTrue();
    }
}
