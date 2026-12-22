package com.roulette.food_app.controller;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.test.web.servlet.client.ExchangeResult;
import org.springframework.util.MultiValueMap;

import com.roulette.food_app.BaseIT;
import com.roulette.food_app.dto.UserResponse;
import com.roulette.food_app.repository.UserRepository;

class AuthControllerTests extends BaseIT {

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
                .isUnauthorized();

        restTestClient.get().uri("/api/auth/me").exchange().expectStatus().isUnauthorized();
    }

    @Test
    void loginForUnknownEmailIsRejected() {
        restTestClient
                .post()
                .uri("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                        """
                        {"email":"nobody@team42.com","password":"WhateverPassword1"}
                        """)
                .exchange()
                .expectStatus()
                .isUnauthorized();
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
