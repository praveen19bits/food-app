package com.roulette.food_app.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.data.redis.autoconfigure.DataRedisConnectionDetails;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.roulette.food_app.BaseIT;
import com.roulette.food_app.FoodAppApplication;
import com.roulette.food_app.repository.UserRepository;

/** UC-002: a login is shared by all server instances and lasts for a limited time. */
class SessionTests extends BaseIT {

    private static final String EMAIL = "ben@team42.com";
    private static final String PASSWORD = "CorrectHorse1";

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private SessionRepository<? extends Session> sessionRepository;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private JdbcConnectionDetails database;

    @Autowired
    private DataRedisConnectionDetails redisConnection;

    @BeforeEach
    void createUser() {
        userRepository.deleteAll();
        authenticate("/api/auth/signup", Map.of("name", "Ben", "email", EMAIL, "password", PASSWORD));
    }

    @Test
    void loginOnOneServerIsValidOnAnother() {
        var standalone = redisConnection.getStandalone();
        try (var otherServer = new SpringApplicationBuilder(FoodAppApplication.class)
                .web(WebApplicationType.SERVLET)
                .run(
                        "--server.port=0",
                        "--spring.docker.compose.enabled=false",
                        "--spring.jmx.enabled=false",
                        "--spring.datasource.url=" + database.getJdbcUrl(),
                        "--spring.datasource.username=" + database.getUsername(),
                        "--spring.datasource.password=" + database.getPassword(),
                        "--spring.data.redis.host=" + standalone.getHost(),
                        "--spring.data.redis.port=" + standalone.getPort())) {
            var otherClient = RestTestClient.bindToServer()
                    .baseUrl("http://localhost:" + otherServer.getEnvironment().getProperty("local.server.port"))
                    .build();

            ResponseCookie fromThisServer = login(true);
            ResponseCookie fromOtherServer = login(otherClient, Map.of("email", EMAIL, "password", PASSWORD));

            assertThat(currentUserStatus(otherClient, fromThisServer)).isEqualTo(HttpStatus.OK);
            assertThat(currentUserStatus(restTestClient, fromOtherServer)).isEqualTo(HttpStatus.OK);
        }
    }

    @Test
    void userReturningAfterAWeekIsStillLoggedIn() {
        ResponseCookie cookie = login(true);
        lastUsed(cookie, Duration.ofDays(7));

        assertThat(currentUserStatus(cookie)).isEqualTo(HttpStatus.OK);
    }

    @Test
    void eachRequestRestartsTheTimeout() {
        ResponseCookie cookie = login(true);
        lastUsed(cookie, Duration.ofDays(13));

        currentUserStatus(cookie);

        assertThat(session(cookie).getLastAccessedTime()).isAfter(Instant.now().minus(Duration.ofMinutes(1)));
        assertThat(redis.getExpire(redisKey(cookie))).isGreaterThan(Duration.ofDays(13).toSeconds());
    }

    @Test
    void expiredSessionIsRejectedUntilTheUserLogsInAgain() {
        ResponseCookie expired = login(true);
        lastUsed(expired, Duration.ofDays(14).plusMinutes(1));

        assertThat(currentUserStatus(expired)).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(currentUserStatus(login(true))).isEqualTo(HttpStatus.OK);
    }

    @Test
    void keptLoginSurvivesClosingTheBrowser() {
        ResponseCookie cookie = login(true);

        // The cookie must outlive the server-side timeout, which each request restarts.
        assertThat(cookie.getMaxAge()).isGreaterThan(Duration.ofDays(365));
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getSameSite()).isEqualTo("Lax");
        assertThat(session(cookie).getMaxInactiveInterval()).isEqualTo(Duration.ofDays(14));
    }

    @Test
    void loginThatIsNotKeptEndsWithTheBrowserAndExpiresSooner() {
        ResponseCookie cookie = login(false);

        assertThat(cookie.getMaxAge()).as("no Max-Age: a browser-session cookie").isNegative();
        assertThat(session(cookie).getMaxInactiveInterval()).isEqualTo(Duration.ofHours(12));

        lastUsed(cookie, Duration.ofHours(12).plusMinutes(1));
        assertThat(currentUserStatus(cookie)).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void loginIsKeptWhenTheRequestDoesNotSay() {
        ResponseCookie cookie = login(restTestClient, Map.of("email", EMAIL, "password", PASSWORD));

        assertThat(session(cookie).getMaxInactiveInterval()).isEqualTo(Duration.ofDays(14));
    }

    @Test
    void sessionThatCanNoLongerBeReadOnlyRequiresANewLogin() {
        ResponseCookie cookie = login(true);
        redis.opsForHash().put(redisKey(cookie), "sessionAttr:SPRING_SECURITY_CONTEXT", "not a serialized object");

        assertThat(currentUserStatus(cookie)).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private ResponseCookie login(boolean keepLoggedIn) {
        return login(restTestClient, Map.of("email", EMAIL, "password", PASSWORD, "keepLoggedIn", keepLoggedIn));
    }

    private static ResponseCookie login(RestTestClient client, Map<String, Object> body) {
        return authenticate(client, "/api/auth/login", body);
    }

    private void authenticate(String uri, Map<String, Object> body) {
        authenticate(restTestClient, uri, body);
    }

    private static ResponseCookie authenticate(RestTestClient client, String uri, Map<String, Object> body) {
        return client.post()
                .uri(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .exchange()
                .expectStatus()
                .is2xxSuccessful()
                .returnResult(String.class)
                .getResponseCookies()
                .getFirst("SESSION");
    }

    private HttpStatusCode currentUserStatus(ResponseCookie cookie) {
        return currentUserStatus(restTestClient, cookie);
    }

    private static HttpStatusCode currentUserStatus(RestTestClient client, ResponseCookie cookie) {
        return client.get()
                .uri("/api/auth/me")
                .header("Cookie", cookie.getName() + "=" + cookie.getValue())
                .exchange()
                .returnResult(String.class)
                .getStatus();
    }

    /**
     * Moves the session's last request into the past, as if the user had been away that long.
     * Saving also recalculates when Redis removes the session.
     */
    private void lastUsed(ResponseCookie cookie, Duration ago) {
        Session session = session(cookie);
        session.setLastAccessedTime(Instant.now().minus(ago));
        save(session);
    }

    private Session session(ResponseCookie cookie) {
        return sessionRepository.findById(sessionId(cookie));
    }

    @SuppressWarnings("unchecked")
    private void save(Session session) {
        ((SessionRepository<Session>) sessionRepository).save(session);
    }

    private static String redisKey(ResponseCookie cookie) {
        return "food-app:session:sessions:" + sessionId(cookie);
    }

    private static String sessionId(ResponseCookie cookie) {
        return new String(Base64.getDecoder().decode(cookie.getValue()), StandardCharsets.UTF_8);
    }
}
