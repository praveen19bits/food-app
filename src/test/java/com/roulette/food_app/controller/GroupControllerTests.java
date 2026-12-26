package com.roulette.food_app.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;

import com.roulette.food_app.BaseIT;
import com.roulette.food_app.entity.MembershipId;
import com.roulette.food_app.repository.GroupRepository;
import com.roulette.food_app.repository.MembershipRepository;

class GroupControllerTests extends BaseIT {

    private static final String PASSWORD = "Password123";

    @Autowired
    private GroupRepository groupRepository;

    @Autowired
    private MembershipRepository membershipRepository;

    @Test
    void createdGroupExistsAndRecordsTheUserAsItsOwner() {
        User sam = signup("Sam", "sam@team42.com");

        var result = createGroup(sam.cookie(), Map.of("name", " Team 42 ", "timeZone", "Asia/Kolkata"));

        assertThat(result.getStatus()).isEqualTo(HttpStatus.CREATED);
        assertThat(result.getResponseBody())
                .containsEntry("name", "Team 42")
                .containsEntry("timeZone", "Asia/Kolkata")
                .containsEntry("ownerId", sam.id())
                .containsOnlyKeys("id", "name", "timeZone", "ownerId");
        long groupId = idOf(result);
        assertThat(groupRepository.findById(groupId)).hasValueSatisfying(group -> {
            assertThat(group.getName()).isEqualTo("Team 42");
            assertThat(group.getOwner().getId()).isEqualTo(sam.id().longValue());
        });
        assertThat(membershipRepository.existsById(new MembershipId(groupId, sam.id().longValue()))).isTrue();
    }

    @Test
    void userWhoLoggedInCanCreateAGroup() {
        // Login and sign-up store different principals in the session.
        User sam = signup("Sam", "sam@team42.com");
        String cookie = sessionCookie(
                post("/api/auth/login", Map.of("email", "SAM@team42.com", "password", PASSWORD), "", false));

        var result = createGroup(cookie, Map.of("name", "Team 42", "timeZone", "Asia/Kolkata"));

        assertThat(result.getStatus()).isEqualTo(HttpStatus.CREATED);
        assertThat(result.getResponseBody()).containsEntry("ownerId", sam.id());
    }

    @Test
    void ownerInTheRequestIsIgnored() {
        User sam = signup("Sam", "sam@team42.com");
        User ben = signup("Ben", "ben@team42.com");

        var result = createGroup(
                sam.cookie(), Map.of("name", "Team 42", "timeZone", "Asia/Kolkata", "ownerId", ben.id()));

        assertThat(result.getStatus()).isEqualTo(HttpStatus.CREATED);
        assertThat(result.getResponseBody()).containsEntry("ownerId", sam.id());
    }

    @Test
    void creatingAGroupRequiresALogin() {
        var result = createGroup("", Map.of("name", "Team 42", "timeZone", "Asia/Kolkata"));

        assertThat(result.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(groupRepository.count()).isZero();
    }

    @Test
    void creatingAGroupRequiresACsrfToken() {
        User sam = signup("Sam", "sam@team42.com");

        var result = post("/api/groups", Map.of("name", "Team 42", "timeZone", "Asia/Kolkata"), sam.cookie(), false);

        assertThat(result.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(groupRepository.count()).isZero();
    }

    static Stream<Arguments> invalidGroups() {
        return Stream.of(
                Arguments.of(null, "Asia/Kolkata", "Group name is required"),
                Arguments.of("   ", "Asia/Kolkata", "Group name is required"),
                Arguments.of("a".repeat(101), "Asia/Kolkata", "Group name must be at most 100 characters"),
                // PostgreSQL cannot store a NUL character
                Arguments.of("Team\0 42", "Asia/Kolkata", "Group name must not contain control characters"),
                Arguments.of("Team 42", null, "Time zone is required"),
                Arguments.of("Team 42", " ", "Time zone is required"),
                Arguments.of("Team 42", "Mars/Phobos", "Time zone must be a known name, such as Asia/Kolkata"),
                // An offset has no daylight saving time, so 12:15 would drift by an hour
                Arguments.of("Team 42", "+05:30", "Time zone must be a known name, such as Asia/Kolkata"));
    }

    @ParameterizedTest
    @MethodSource("invalidGroups")
    void invalidGroupIsRejectedNamingTheProblem(String name, String timeZone, String message) {
        User sam = signup("Sam", "sam@team42.com");
        Map<String, Object> body = new HashMap<>();
        body.put("name", name);
        body.put("timeZone", timeZone);

        var result = createGroup(sam.cookie(), body);

        assertThat(result.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(result.getResponseBody())
                .containsEntry("detail", message)
                .containsEntry("errors", List.of(message));
        assertThat(groupRepository.count()).isZero();
    }

    @Test
    void groupNameMayHave100Characters() {
        User sam = signup("Sam", "sam@team42.com");

        var result = createGroup(sam.cookie(), Map.of("name", "a".repeat(100), "timeZone", "Asia/Kolkata"));

        assertThat(result.getStatus()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void newGroupsRestaurantListIsEmpty() {
        User sam = signup("Sam", "sam@team42.com");
        long groupId = idOf(createGroup(sam.cookie(), Map.of("name", "Team 42", "timeZone", "Asia/Kolkata")));

        restTestClient
                .get()
                .uri("/api/groups/{id}/restaurants", groupId)
                .header("Cookie", sam.cookie())
                .exchange()
                .expectStatus()
                .isOk()
                .expectBody(new ParameterizedTypeReference<List<Map<String, Object>>>() {})
                .isEqualTo(List.of());
    }

    @Test
    void groupLooksNonExistentToANonMember() {
        User sam = signup("Sam", "sam@team42.com");
        User ben = signup("Ben", "ben@team42.com");
        long groupId = idOf(createGroup(sam.cookie(), Map.of("name", "Team 42", "timeZone", "Asia/Kolkata")));

        var hidden = getRestaurants(groupId, ben.cookie());
        var missing = getRestaurants(Long.MAX_VALUE, ben.cookie());

        assertThat(hidden.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(missing.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(hidden.getResponseBody()).containsEntry("detail", "Group not found");
        assertThat(missing.getResponseBody()).containsEntry("detail", "Group not found");
    }

    @Test
    void restaurantListRequiresALogin() {
        assertThat(getRestaurants(1, "").getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    private record User(Integer id, String cookie) {}

    private User signup(String name, String email) {
        var result = post(
                "/api/auth/signup", Map.of("name", name, "email", email, "password", PASSWORD), "", false);
        assertThat(result.getStatus()).isEqualTo(HttpStatus.CREATED);
        return new User((Integer) result.getResponseBody().get("id"), sessionCookie(result));
    }

    private static String sessionCookie(EntityExchangeResult<?> result) {
        return "SESSION=" + result.getResponseCookies().getFirst("SESSION").getValue();
    }

    private static long idOf(EntityExchangeResult<Map<String, Object>> created) {
        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        return ((Number) created.getResponseBody().get("id")).longValue();
    }

    private EntityExchangeResult<Map<String, Object>> createGroup(String cookie, Map<String, Object> body) {
        return post("/api/groups", body, cookie, true);
    }

    private EntityExchangeResult<Map<String, Object>> post(
            String uri, Map<String, Object> body, String cookie, boolean withCsrfToken) {
        return restTestClient
                .post()
                .uri(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .headers(headers -> {
                    if (withCsrfToken) {
                        headers.set("Cookie", cookie.isEmpty() ? "XSRF-TOKEN=token" : cookie + "; XSRF-TOKEN=token");
                        headers.set("X-XSRF-TOKEN", "token");
                    } else if (!cookie.isEmpty()) {
                        headers.set("Cookie", cookie);
                    }
                })
                .body(body)
                .exchange()
                .expectBody(new ParameterizedTypeReference<Map<String, Object>>() {})
                .returnResult();
    }

    private EntityExchangeResult<Map<String, Object>> getRestaurants(long groupId, String cookie) {
        return restTestClient
                .get()
                .uri("/api/groups/{id}/restaurants", groupId)
                .headers(headers -> {
                    if (!cookie.isEmpty()) {
                        headers.set("Cookie", cookie);
                    }
                })
                .exchange()
                .expectBody(new ParameterizedTypeReference<Map<String, Object>>() {})
                .returnResult();
    }
}
