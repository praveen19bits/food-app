package com.roulette.food_app.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.test.web.servlet.client.ExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

import com.roulette.food_app.BaseIT;
import com.roulette.food_app.FoodAppApplication;
import com.roulette.food_app.repository.UserRepository;

/**
 * A login is shared by all server instances and lasts for a limited time (UC-002), and
 * logging out ends it on all of them (UC-003).
 */
class SessionTests extends BaseIT {

    private static final String EMAIL = "ben@team42.com";
    private static final String PASSWORD = "CorrectHorse1";
    /** Always allowed by CorsConfig, and a different origin from the test server. */
    private static final String FRONTEND_ORIGIN = "http://localhost:5173";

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
        try (var otherServer = startOtherServer()) {
            var otherClient = clientOf(otherServer);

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

    @Test
    void logoutEndsTheSessionOnEveryServer() {
        try (var otherServer = startOtherServer()) {
            var otherClient = clientOf(otherServer);
            ResponseCookie cookie = login(true);
            assertThat(currentUserStatus(restTestClient, cookie)).isEqualTo(HttpStatus.OK);
            assertThat(currentUserStatus(otherClient, cookie)).isEqualTo(HttpStatus.OK);

            assertThat(logout(otherClient, cookie).getStatus()).isEqualTo(HttpStatus.NO_CONTENT);

            assertThat(currentUserStatus(restTestClient, cookie)).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(currentUserStatus(otherClient, cookie)).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(redis.hasKey(redisKey(cookie))).isFalse();
        }
    }

    @Test
    void protectedEndpointsRejectALoggedOutSession() {
        ResponseCookie cookie = login(true);
        // Past the login check, a path that doesn't exist is a 404.
        assertThat(status(restTestClient, "/api/does-not-exist", cookie)).isEqualTo(HttpStatus.NOT_FOUND);

        logout(restTestClient, cookie);

        assertThat(status(restTestClient, "/api/does-not-exist", cookie)).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void requestStillRunningDuringLogoutDoesNotReviveTheSession() {
        ResponseCookie cookie = login(true);
        Session loadedBeforeLogout = session(cookie);

        logout(restTestClient, cookie);

        loadedBeforeLogout.setLastAccessedTime(Instant.now());
        assertThatThrownBy(() -> save(loadedBeforeLogout)).isInstanceOf(IllegalStateException.class);
        assertThat(redis.hasKey(redisKey(cookie))).isFalse();
        assertThat(currentUserStatus(cookie)).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void sessionLeftIncompleteByASaveDuringLogoutCountsAsLoggedOut() {
        ResponseCookie cookie = login(true);
        // What remains when logout deletes the session just before a save writes its changes.
        redis.opsForHash().keys(redisKey(cookie)).stream()
                .filter(field -> !field.equals("lastAccessedTime"))
                .forEach(field -> redis.opsForHash().delete(redisKey(cookie), field));
        assertThat(redis.opsForHash().keys(redisKey(cookie))).containsExactly("lastAccessedTime");

        assertThat(currentUserStatus(cookie)).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(redis.hasKey(redisKey(cookie))).isFalse();
    }

    @Test
    void frontendOnAnotherOriginCanLogOut() {
        var login = restTestClient
                .post()
                .uri("/api/auth/login")
                .header("Origin", FRONTEND_ORIGIN)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("email", EMAIL, "password", PASSWORD))
                .exchange()
                .returnResult(String.class);
        ResponseCookie session = login.getResponseCookies().getFirst("SESSION");
        String csrfCookie =
                login.getResponseCookies().get("XSRF-TOKEN").getLast().getValue();
        String csrfToken = login.getResponseHeaders().getFirst("X-XSRF-TOKEN");
        assertThat(csrfToken).isEqualTo(csrfCookie);
        assertThat(login.getResponseHeaders().getAccessControlExposeHeaders()).contains("X-XSRF-TOKEN");

        var preflight = preflightLogout(FRONTEND_ORIGIN);
        assertThat(preflight.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(preflight.getResponseHeaders().getAccessControlAllowOrigin()).isEqualTo(FRONTEND_ORIGIN);
        assertThat(preflight.getResponseHeaders().getAccessControlAllowCredentials()).isTrue();
        assertThat(preflight.getResponseHeaders().getAccessControlAllowHeaders())
                .containsExactlyInAnyOrder("content-type", "x-xsrf-token");

        var logout = restTestClient
                .post()
                .uri("/api/auth/logout")
                .header("Origin", FRONTEND_ORIGIN)
                .header("Cookie", "SESSION=" + session.getValue() + "; XSRF-TOKEN=" + csrfCookie)
                .header("X-XSRF-TOKEN", csrfToken)
                .exchange()
                .returnResult(String.class);
        assertThat(logout.getStatus()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(logout.getResponseHeaders().getAccessControlAllowOrigin()).isEqualTo(FRONTEND_ORIGIN);
        assertThat(currentUserStatus(session)).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void unknownOriginIsRefused() {
        var preflight = preflightLogout("https://evil.example");

        assertThat(preflight.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(preflight.getResponseHeaders().getAccessControlAllowOrigin()).isNull();
    }

    @Test
    void logoutRemovesTheSessionCookieFromTheBrowser() {
        ResponseCookie removed =
                logout(restTestClient, login(true)).getResponseCookies().getFirst("SESSION");

        assertThat(removed).isNotNull();
        assertThat(removed.getValue()).isEmpty();
        assertThat(removed.getMaxAge()).isZero();
        // A browser only removes the cookie if the path matches the one it was set with.
        assertThat(removed.getPath()).isEqualTo("/");
    }

    @Test
    void logoutLeavesTheUsersOtherLoginsAlone() {
        ResponseCookie phone = login(true);
        ResponseCookie laptop = login(true);

        logout(restTestClient, laptop);

        assertThat(currentUserStatus(laptop)).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(currentUserStatus(phone)).isEqualTo(HttpStatus.OK);
    }

    @Test
    void logoutSucceedsWhenTheSessionHasAlreadyEnded() {
        ResponseCookie cookie = login(true);
        logout(restTestClient, cookie);

        assertThat(logout(restTestClient, cookie).getStatus()).isEqualTo(HttpStatus.NO_CONTENT);
    }

    @Test
    void logoutInASecondWindowReportsThatTheSessionHasEnded() {
        ResponseCookie cookie = login(true);
        logout(restTestClient, cookie);

        // The first logout also removed the CSRF cookie, which all windows share. The 401
        // makes the frontend open the login page; a 403 would look like a failed logout.
        assertThat(logoutWithoutCsrfToken(cookie)).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void logoutWithoutACsrfTokenIsRejectedAndKeepsTheSession() {
        ResponseCookie cookie = login(true);

        assertThat(logoutWithoutCsrfToken(cookie)).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(currentUserStatus(cookie)).isEqualTo(HttpStatus.OK);
    }

    /** Starts a second instance of the application on the same database and Redis. */
    private ConfigurableApplicationContext startOtherServer() {
        var standalone = redisConnection.getStandalone();
        return new SpringApplicationBuilder(FoodAppApplication.class)
                .web(WebApplicationType.SERVLET)
                .run(
                        "--server.port=0",
                        "--spring.docker.compose.enabled=false",
                        "--spring.jmx.enabled=false",
                        "--app.jobs.enabled=false",
                        "--spring.datasource.url=" + database.getJdbcUrl(),
                        "--spring.datasource.username=" + database.getUsername(),
                        "--spring.datasource.password=" + database.getPassword(),
                        "--spring.data.redis.host=" + standalone.getHost(),
                        "--spring.data.redis.port=" + standalone.getPort());
    }

    private static RestTestClient clientOf(ConfigurableApplicationContext server) {
        return RestTestClient.bindToServer()
                .baseUrl("http://localhost:" + server.getEnvironment().getProperty("local.server.port"))
                .build();
    }

    private static ExchangeResult logout(RestTestClient client, ResponseCookie cookie) {
        // The server accepts any token that is the same in the cookie and the header.
        return client.post()
                .uri("/api/auth/logout")
                .header("Cookie", cookie.getName() + "=" + cookie.getValue() + "; XSRF-TOKEN=token")
                .header("X-XSRF-TOKEN", "token")
                .exchange()
                .returnResult(String.class);
    }

    private ExchangeResult preflightLogout(String origin) {
        return restTestClient
                .options()
                .uri("/api/auth/logout")
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "content-type,x-xsrf-token")
                .exchange()
                .returnResult(String.class);
    }

    private HttpStatusCode logoutWithoutCsrfToken(ResponseCookie cookie) {
        return restTestClient
                .post()
                .uri("/api/auth/logout")
                .header("Cookie", cookie.getName() + "=" + cookie.getValue())
                .exchange()
                .returnResult(String.class)
                .getStatus();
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
        return status(client, "/api/auth/me", cookie);
    }

    private static HttpStatusCode status(RestTestClient client, String uri, ResponseCookie cookie) {
        return client.get()
                .uri(uri)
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
