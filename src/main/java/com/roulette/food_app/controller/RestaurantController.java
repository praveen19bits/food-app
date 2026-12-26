package com.roulette.food_app.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.roulette.food_app.dto.RestaurantRequest;
import com.roulette.food_app.service.RestaurantDetails;
import com.roulette.food_app.service.RestaurantService;

import jakarta.validation.Valid;

/**
 * HTTP API for a group's restaurants (UC-009 to UC-011).
 *
 * <p>Every endpoint responds {@code 404} to users who are not in the group. Those that change
 * the list respond {@code 403} to members who are not the owner, and {@code 400} for invalid
 * data. The names alone are at {@code GET /api/groups/{groupId}/restaurants}.
 */
@RestController
public class RestaurantController {

    private final RestaurantService restaurantService;

    public RestaurantController(RestaurantService restaurantService) {
        this.restaurantService = restaurantService;
    }

    /**
     * Shows cuisine, rating, opening hours and menu of the restaurants on the list. Responds
     * {@code 503} within about a second if they can't be read.
     */
    @GetMapping("/api/groups/{groupId}/restaurants/details")
    public List<RestaurantDetails> detailsOfGroup(@PathVariable long groupId, Authentication authentication) {
        return restaurantService.detailsOfGroup(groupId, authentication.getName());
    }

    /**
     * Shows the same details for the restaurants offered in a round. Separate from the round
     * itself, so that members can vote before the details arrive, or without them (UC-011).
     */
    @GetMapping("/api/rounds/{roundId}/restaurants")
    public List<RestaurantDetails> detailsOfRound(@PathVariable long roundId, Authentication authentication) {
        return restaurantService.detailsOfRound(roundId, authentication.getName());
    }

    /** Adds a restaurant to the list. Responds {@code 201}. */
    @PostMapping("/api/groups/{groupId}/restaurants")
    @ResponseStatus(HttpStatus.CREATED)
    public RestaurantDetails add(
            @PathVariable long groupId, @Valid @RequestBody RestaurantRequest request, Authentication authentication) {
        return restaurantService.add(groupId, authentication.getName(), request.toCmd());
    }

    /** Replaces a restaurant's data. Fields that are left out become empty. */
    @PutMapping("/api/groups/{groupId}/restaurants/{restaurantId}")
    public RestaurantDetails update(
            @PathVariable long groupId,
            @PathVariable long restaurantId,
            @Valid @RequestBody RestaurantRequest request,
            Authentication authentication) {
        return restaurantService.update(groupId, restaurantId, authentication.getName(), request.toCmd());
    }

    /** Takes a restaurant off the list for future rounds. Responds {@code 204}. */
    @DeleteMapping("/api/groups/{groupId}/restaurants/{restaurantId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable long groupId, @PathVariable long restaurantId, Authentication authentication) {
        restaurantService.remove(groupId, restaurantId, authentication.getName());
    }
}
