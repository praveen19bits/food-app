package com.roulette.food_app.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.StreamSupport;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.roulette.food_app.ApiIT;

class InvitationTests extends ApiIT {

    @Test
    void ownerGetsAnInviteCodeThatStaysTheSame() {
        User sam = signup("Sam");
        long group = createGroup(sam, "Team 42");

        String code = ok(post(sam, null, "/api/groups/{id}/invite", group)).body().get("code").asString();

        assertThat(code).matches("[A-Za-z0-9_-]{16,32}");
        assertThat(ok(post(sam, null, "/api/groups/{id}/invite", group)).body().get("code").asString())
                .isEqualTo(code);
    }

    @Test
    void replacingTheCodeInvalidatesTheOldOne() {
        User sam = signup("Sam");
        User priya = signup("Priya");
        long group = createGroup(sam, "Team 42");
        String old = post(sam, null, "/api/groups/{id}/invite", group).body().get("code").asString();

        String replacement =
                ok(post(sam, null, "/api/groups/{id}/invite?replace=true", group)).body().get("code").asString();

        assertThat(replacement).isNotEqualTo(old);
        assertThat(post(priya, null, "/api/invites/{code}/join", old).status()).isEqualTo(HttpStatus.NOT_FOUND);
        ok(post(priya, null, "/api/invites/{code}/join", replacement));
    }

    @Test
    void userWithAValidCodeBecomesAMember() {
        User sam = signup("Sam");
        User priya = signup("Priya");
        long group = createGroup(sam, "Team 42");
        String code = post(sam, null, "/api/groups/{id}/invite", group).body().get("code").asString();
        assertThat(get(priya, "/api/groups/{id}", group).status()).isEqualTo(HttpStatus.NOT_FOUND);

        Response joined = ok(post(priya, null, "/api/invites/{code}/join", code));

        assertThat(joined.body().get("id").asLong()).isEqualTo(group);
        assertThat(joined.body().get("name").asString()).isEqualTo("Team 42");
        Response seen = ok(get(priya, "/api/groups/{id}", group));
        assertThat(seen.body().get("owner").asBoolean()).isFalse();
    }

    @Test
    void openingTheLinkTwiceIsHarmless() {
        User sam = signup("Sam");
        User priya = signup("Priya");
        long group = createGroup(sam, "Team 42");
        String code = post(sam, null, "/api/groups/{id}/invite", group).body().get("code").asString();

        ok(post(priya, null, "/api/invites/{code}/join", code));
        ok(post(priya, null, "/api/invites/{code}/join", code));
        ok(post(sam, null, "/api/invites/{code}/join", code));

        assertThat(jdbc.sql("SELECT count(*) FROM membership").query(Long.class).single()).isEqualTo(2);
    }

    @Test
    void invalidCodeGivesNoAccess() {
        User ben = signup("Ben");
        User sam = signup("Sam");
        long group = createGroup(sam, "Team 42");

        Response rejected = post(ben, null, "/api/invites/{code}/join", "not-a-real-code");

        assertThat(rejected.status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(rejected.detail()).isEqualTo("This invite link is not valid");
        assertThat(get(ben, "/api/groups/{id}", group).status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(StreamSupport.stream(get(ben, "/api/groups").body().spliterator(), false)).isEmpty();
    }

    @Test
    void joiningRequiresALogin() {
        assertThat(post(null, null, "/api/invites/{code}/join", "code").status()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void onlyTheOwnerCanInvite() {
        User sam = signup("Sam");
        User ben = signup("Ben");
        User eve = signup("Eve");
        long group = createGroup(sam, "Team 42");
        join(sam, ben, group);

        assertThat(post(ben, null, "/api/groups/{id}/invite", group).status()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(post(eve, null, "/api/groups/{id}/invite", group).status()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
