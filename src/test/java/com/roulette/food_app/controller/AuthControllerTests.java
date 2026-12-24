package com.roulette.food_app.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.ExchangeResult;
import org.springframework.util.MultiValueMap;

import com.roulette.food_app.BaseIT;
import com.roulette.food_app.dto.UserResponse;
import com.roulette.food_app.repository.UserRepository;

@ExtendWith(OutputCaptureExtension.class)
class AuthControllerTests extends BaseIT {

    private static final String SESSION_COOKIE = "JSESSIONID";

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void cleanDatabase() {
        userRepository.deleteAll();
    }

    @Test
    void signupCreatesAccountAndLogsUserIn() {
        var result = restTestClient
                .post()
                .uri("/api/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                        """
                        {"name":"Priya Nair","email":"priya@team42.com","password":"Secret123"}
                        """)
                .exchange()
                .expectStatus()
                .isCreated()
                .returnResult(UserResponse.class);

        UserResponse created = result.getResponseBody();
        assertThat(created.email()).isEqualTo("priya@team42.com");
        assertThat(created.name()).isEqualTo("Priya Nair");
        assertThat(created.id()).isNotNull();

        // The session established by signup keeps the user authenticated for
        // subsequent requests, regardless of which server instance handles them.
        restTestClient
                .get()
                .uri("/api/auth/me")
                .header("Cookie", cookieHeader(result))
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(UserResponse.class)
                .value(me -> assertThat(me.email()).isEqualTo("priya@team42.com"));
    }

    @Test
    void signupRejectsDuplicateEmail() {
        signup("ben@team42.com", "Password123");

        restTestClient
                .post()
                .uri("/api/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                        """
                        {"name":"Ben Impostor","email":"ben@team42.com","password":"Password456"}
                        """)
                .exchange()
                .expectStatus()
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void loginWithCorrectCredentialsAuthenticatesUserAndEstablishesSession() {
        signup("sam@team42.com", "CorrectHorse1");

        var result = restTestClient
                .post()
                .uri("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                        """
                        {"email":"sam@team42.com","password":"CorrectHorse1"}
                        """)
                .exchange()
                .expectStatus()
                .isOk()
                .returnResult(UserResponse.class);

        assertThat(result.getResponseBody().email()).isEqualTo("sam@team42.com");

        restTestClient
                .get()
                .uri("/api/auth/me")
                .header("Cookie", cookieHeader(result))
                .exchange()
                .expectStatus()
                .isOk();
    }

    @Test
    void loginWithWrongPasswordIsRejectedAndCreatesNoSession() {
        signup("kenji@team42.com", "RightPassword1");

        restTestClient
                .post()
                .uri("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                        """
                        {"email":"kenji@team42.com","password":"WrongPassword1"}
                        """)
                .exchange()
                .expectStatus()
                .isUnauthorized()
                .expectCookie()
                .doesNotExist(SESSION_COOKIE)
                .expectBody()
                .jsonPath("$.detail")
                .isEqualTo("Invalid email or password");
    }

    @Test
    void loginForUnknownEmailIsRejectedExactlyLikeAWrongPassword() {
        signup("kenji@team42.com", "RightPassword1");

        var wrongPassword = login("kenji@team42.com", "WrongPassword1", "");
        var unknownEmail = login("nobody@team42.com", "WrongPassword1", "");

        assertThat(unknownEmail.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(unknownEmail.getStatus()).isEqualTo(wrongPassword.getStatus());
        assertThat(withoutTimestamp(unknownEmail.getResponseBody()))
                .isEqualTo(withoutTimestamp(wrongPassword.getResponseBody()));
        assertThat(unknownEmail.getResponseCookies()).doesNotContainKey(SESSION_COOKIE);
    }

    @Test
    void loginIgnoresEmailLetterCase() {
        signup("sam@team42.com", "CorrectHorse1");

        assertThat(login("SAM@Team42.com", "CorrectHorse1", "").getStatus()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void signupRejectsRegisteredEmailInAnyLetterCase() {
        signup("ben@team42.com", "Password123");

        var result = trySignup("Ben Impostor", "BEN@Team42.COM", "Password456");

        assertThat(result.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(result.getResponseBody())
                .containsEntry("title", "Email Already Registered")
                .containsEntry("detail", "An account with email ben@team42.com already exists");
        assertThat(result.getResponseCookies()).doesNotContainKey(SESSION_COOKIE);
        assertThat(userRepository.count()).isEqualTo(1);
    }

    static Stream<Arguments> invalidSignups() {
        return Stream.of(
                Arguments.of("", "priya@team42.com", "Secret123", "Name is required"),
                Arguments.of("   ", "priya@team42.com", "Secret123", "Name is required"),
                Arguments.of(null, "priya@team42.com", "Secret123", "Name is required"),
                Arguments.of("Priya", "not-an-email", "Secret123", "Email must be valid"),
                Arguments.of("Priya", "priya@team42.com", "Short77", "Password must be at least 8 characters"),
                // BCrypt hashes at most 72 bytes, which is fewer characters outside ASCII
                Arguments.of("Priya", "priya@team42.com", "a".repeat(73), "Password must be at most 72 bytes"),
                Arguments.of("Priya", "priya@team42.com", "é".repeat(37), "Password must be at most 72 bytes"));
    }

    @ParameterizedTest
    @MethodSource("invalidSignups")
    void signupRejectsInvalidInputNamingTheProblem(String name, String email, String password, String message) {
        var result = trySignup(name, email, password);

        assertThat(result.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(result.getResponseBody())
                .containsEntry("detail", message)
                .containsEntry("errors", List.of(message));
        assertThat(result.getResponseCookies()).doesNotContainKey(SESSION_COOKIE);
        assertThat(userRepository.count()).isZero();
    }

    @Test
    void rejectedPasswordIsNeitherReturnedNorLogged(CapturedOutput output) {
        var result = trySignup("Priya", "priya@team42.com", "Zx9!pq");

        assertThat(result.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(result.getResponseBody().toString()).doesNotContain("Zx9!pq");
        assertThat(output.getAll()).doesNotContain("Zx9!pq");
    }

    @Test
    void passwordsAreNotLoggedWhenWebDebugLoggingIsOn(CapturedOutput output) {
        // Only the server side: the test's own HTTP client logs request bodies at DEBUG too.
        String serverLogger = "org.springframework.web.servlet";
        LoggingSystem loggingSystem = LoggingSystem.get(getClass().getClassLoader());
        loggingSystem.setLogLevel(serverLogger, LogLevel.DEBUG);
        try {
            trySignup("Priya", "priya@team42.com", "Zx9!pq");
            trySignup("Priya", "priya@team42.com", "Accepted-Pw1");
            login("priya@team42.com", "Accepted-Pw1", "");
        } finally {
            loggingSystem.setLogLevel(serverLogger, null);
        }

        assertThat(output.getAll())
                .as("web debug logging was on")
                .contains("SignupRequest[name=Priya", "LoginRequest[email=priya@team42.com");
        assertThat(output.getAll()).doesNotContain("Zx9!pq").doesNotContain("Accepted-Pw1");
    }

    @Test
    void signupAcceptsPasswordsAtBothLengthLimits() {
        assertThat(trySignup("Min", "min@team42.com", "a".repeat(8)).getStatus()).isEqualTo(HttpStatus.CREATED);
        assertThat(trySignup("Max", "max@team42.com", "a".repeat(72)).getStatus()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void loginReplacesTheCallersExistingSessionId() {
        // Session fixation: an ID planted in the victim's browser must not become
        // the ID of the victim's authenticated session.
        String plantedCookie = sessionCookie(trySignup("Mallory", "mallory@team42.com", "Password123"));
        signup("sam@team42.com", "CorrectHorse1");

        var result = login("sam@team42.com", "CorrectHorse1", plantedCookie);

        assertThat(result.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(result.getResponseCookies()).containsKey(SESSION_COOKIE);
        assertThat(sessionCookie(result)).isNotEqualTo(plantedCookie);
        restTestClient
                .get()
                .uri("/api/auth/me")
                .header("Cookie", plantedCookie)
                .exchange()
                .expectStatus()
                .isUnauthorized();
    }

    @Test
    void loginRejectsAPasswordThatOnlyMatchesInItsFirst72Bytes() {
        String password = "a".repeat(72);
        signup("max@team42.com", password);

        var result = login("max@team42.com", password + "WRONG", "");

        assertThat(result.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(result.getResponseBody()).containsEntry("detail", "Invalid email or password");
        assertThat(result.getResponseCookies()).doesNotContainKey(SESSION_COOKIE);
    }

    @Test
    void loginReplacesTheCallersExistingCsrfToken() {
        signup("sam@team42.com", "CorrectHorse1");

        var result = login("sam@team42.com", "CorrectHorse1", "XSRF-TOKEN=planted-token");

        assertThat(result.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(result.getResponseCookies()).containsKey("XSRF-TOKEN");
        // The old token's removal is sent first; the browser keeps the last cookie.
        assertThat(result.getResponseCookies().get("XSRF-TOKEN").getLast().getValue())
                .isNotBlank()
                .isNotEqualTo("planted-token");
    }

    private EntityExchangeResult<Map<String, Object>> trySignup(String name, String email, String password) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("email", email);
        body.put("password", password);
        return post("/api/auth/signup", body, "");
    }

    private EntityExchangeResult<Map<String, Object>> login(String email, String password, String cookie) {
        return post("/api/auth/login", Map.of("email", email, "password", password), cookie);
    }

    private EntityExchangeResult<Map<String, Object>> post(String uri, Map<String, Object> body, String cookie) {
        return restTestClient
                .post()
                .uri(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .headers(headers -> {
                    if (!cookie.isEmpty()) {
                        headers.set("Cookie", cookie);
                    }
                })
                .body(body)
                .exchange()
                .expectBody(new ParameterizedTypeReference<Map<String, Object>>() {})
                .returnResult();
    }

    private static String sessionCookie(ExchangeResult result) {
        return SESSION_COOKIE + "=" + result.getResponseCookies().getFirst(SESSION_COOKIE).getValue();
    }

    private static Map<String, Object> withoutTimestamp(Map<String, Object> body) {
        Map<String, Object> copy = new HashMap<>(body);
        copy.remove("timestamp");
        return copy;
    }

    private void signup(String email, String password) {
        restTestClient
                .post()
                .uri("/api/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"name\":\"Test User\",\"email\":\"" + email + "\",\"password\":\"" + password + "\"}")
                .exchange()
                .expectStatus()
                .isCreated();
    }

    /** Builds a request Cookie header from a previous response's Set-Cookie values. */
    private String cookieHeader(ExchangeResult result) {
        MultiValueMap<String, ResponseCookie> cookies = result.getResponseCookies();
        StringBuilder header = new StringBuilder();
        cookies.values().forEach(list -> list.forEach(cookie -> {
            if (!header.isEmpty()) {
                header.append("; ");
            }
            header.append(cookie.getName()).append('=').append(cookie.getValue());
        }));
        return header.toString();
    }
}
