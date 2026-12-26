package com.roulette.food_app;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.client.EntityExchangeResult;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Integration tests that follow the PRD's journeys over HTTP, as several logged-in users. */
public abstract class ApiIT extends BaseIT {

    /** Mario's 0, Sakura 1, Udupi 2: the order in which {@link #team42()} adds them. */
    protected static final List<String> RESTAURANTS =
            List.of("Mario's Pizzeria", "Sakura Kitchen", "Udupi Krishna Bhavan");

    @Autowired
    protected JsonMapper jsonMapper;

    @Autowired
    protected JdbcClient jdbc;

    @Autowired
    private StringRedisTemplate redis;

    protected record User(long id, String name, String email, String cookie) {}

    protected record Response(HttpStatusCode status, JsonNode body, HttpHeaders headers) {

        // Record constructors are as visible as the record, which hides them from other packages.
        public Response {}

        public String detail() {
            return body.path("detail").asString();
        }
    }

    /** A group with restaurants, its owner Sam and its member Ben. */
    protected record Team(long id, User sam, User ben, List<Long> restaurants) {}

    /** Tests reuse the same emails, and Redis is not emptied between them. */
    @BeforeEach
    void resetVoteLimits() {
        redis.delete(redis.keys("food-app:vote-limit:*"));
    }

    protected User signup(String name) {
        String email = name.toLowerCase() + "@team42.com";
        EntityExchangeResult<byte[]> result = restTestClient
                .post()
                .uri("/api/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("name", name, "email", email, "password", "Password123"))
                .exchange()
                .expectBody()
                .returnResult();
        assertThat(result.getStatus()).isEqualTo(HttpStatus.CREATED);
        String cookie = "SESSION=" + result.getResponseCookies().getFirst("SESSION").getValue();
        return new User(jsonMapper.readTree(result.getResponseBody()).get("id").asLong(), name, email, cookie);
    }

    protected Response get(User user, String uri, Object... variables) {
        return send(HttpMethod.GET, user, null, Map.of(), uri, variables);
    }

    protected Response post(User user, Object body, String uri, Object... variables) {
        return send(HttpMethod.POST, user, body, Map.of(), uri, variables);
    }

    protected Response put(User user, Object body, String uri, Object... variables) {
        return send(HttpMethod.PUT, user, body, Map.of(), uri, variables);
    }

    protected Response delete(User user, String uri, Object... variables) {
        return send(HttpMethod.DELETE, user, null, Map.of(), uri, variables);
    }

    /** @param user {@code null} to send the request without a login */
    protected Response send(
            HttpMethod method, User user, Object body, Map<String, String> headers, String uri, Object... variables) {
        var request = restTestClient.method(method).uri(uri, variables).headers(all -> {
            all.set("Cookie", (user == null ? "" : user.cookie() + "; ") + "XSRF-TOKEN=token");
            all.set("X-XSRF-TOKEN", "token");
            headers.forEach(all::set);
        });
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).body(body);
        }
        var result = request.exchange().expectBody().returnResult();
        byte[] content = result.getResponseBody();
        return new Response(
                result.getStatus(),
                content == null || content.length == 0 ? jsonMapper.createObjectNode() : jsonMapper.readTree(content),
                result.getResponseHeaders());
    }

    protected Response ok(Response response) {
        assertThat(response.status().is2xxSuccessful())
                .as("%s %s", response.status(), response.body())
                .isTrue();
        return response;
    }

    protected long createGroup(User owner, String name) {
        return ok(post(owner, Map.of("name", name, "timeZone", morningZone()), "/api/groups")).body().get("id").asLong();
    }

    protected void join(User owner, User member, long groupId) {
        String code = ok(post(owner, null, "/api/groups/{id}/invite", groupId)).body().get("code").asString();
        ok(post(member, null, "/api/invites/{code}/join", code));
    }

    protected long addRestaurant(User owner, long groupId, String name) {
        return ok(post(owner, Map.of("name", name), "/api/groups/{id}/restaurants", groupId)).body().get("id").asLong();
    }

    protected Team team42() {
        User sam = signup("Sam");
        User ben = signup("Ben");
        long groupId = createGroup(sam, "Team 42");
        join(sam, ben, groupId);
        List<Long> restaurants = RESTAURANTS.stream().map(name -> addRestaurant(sam, groupId, name)).toList();
        return new Team(groupId, sam, ben, restaurants);
    }

    protected long openRound(Team team) {
        return ok(post(team.sam(), Map.of(), "/api/groups/{id}/rounds", team.id())).body().get("id").asLong();
    }

    protected Response vote(User user, long roundId, long restaurantId) {
        return put(user, Map.of("restaurantId", restaurantId), "/api/rounds/{id}/vote", roundId);
    }

    protected Response close(User user, long roundId) {
        return post(user, null, "/api/rounds/{id}/close", roundId);
    }

    /**
     * Moves the closing time to a moment ago, as if the round had been open until now. In the
     * app a closing time never changes, so the server may still remember the old one: this
     * waits for the second that rounds are cached.
     */
    protected void letClosingTimePass(long roundId) {
        jdbc.sql("UPDATE lunch_round SET closes_at = now() - interval '1 second' WHERE id = ?")
                .param(roundId)
                .update();
        try {
            Thread.sleep(1100);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A zone where it is 8 in the morning, so that a round can open and close at 12:15 at any hour. */
    protected static String morningZone() {
        int offset = 8 - Instant.now().atZone(ZoneOffset.UTC).getHour();
        // Etc zones are named with the opposite sign, and go from UTC-12 to UTC+14.
        if (offset < -12) {
            offset += 24;
        }
        return offset == 0 ? "Etc/GMT" : "Etc/GMT" + (offset > 0 ? "-" + offset : "+" + -offset);
    }
}
