package com.roulette.food_app.controller;

import java.time.LocalDate;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.roulette.food_app.dto.OpenRoundRequest;
import com.roulette.food_app.dto.VoteRequest;
import com.roulette.food_app.service.RoundHistory;
import com.roulette.food_app.service.RoundResult;
import com.roulette.food_app.service.RoundService;
import com.roulette.food_app.service.VoteResult;
import com.roulette.food_app.service.VoteService;

import jakarta.validation.Valid;

/**
 * HTTP API for rounds and votes (UC-012 to UC-029, UC-040 to UC-043).
 *
 * <p>Every endpoint responds {@code 404} to users who are not in the group.
 */
@RestController
public class RoundController {

    private final RoundService roundService;
    private final VoteService voteService;

    public RoundController(RoundService roundService, VoteService voteService) {
        this.roundService = roundService;
        this.voteService = voteService;
    }

    /**
     * Opens today's round, for the owner. Responds {@code 201} with the round, {@code 400} if
     * the closing time has passed, {@code 403} for other members and {@code 409} if there
     * already was a round today or the group has no restaurants.
     */
    @PostMapping("/api/groups/{groupId}/rounds")
    @ResponseStatus(HttpStatus.CREATED)
    public RoundResult open(
            @PathVariable long groupId, @Valid @RequestBody OpenRoundRequest request, Authentication authentication) {
        long roundId = roundService.open(groupId, authentication.getName(), request.closingTime(), request.title());
        return roundService.get(roundId, authentication.getName());
    }

    /** Lists past rounds with their winners, 20 at a time, newest first. */
    @GetMapping("/api/groups/{groupId}/rounds")
    public RoundHistory history(
            @PathVariable long groupId, @RequestParam(required = false) LocalDate before, Authentication authentication) {
        return roundService.history(groupId, authentication.getName(), before);
    }

    /** Shows a round with live vote counts. Made to be requested every second; never rate-limited. */
    @GetMapping("/api/rounds/{roundId}")
    public RoundResult get(@PathVariable long roundId, Authentication authentication) {
        return roundService.get(roundId, authentication.getName());
    }

    /**
     * Closes a round early, for the owner, and responds with the result without waiting for
     * members to be notified. Repeating it is harmless. Responds {@code 403} to other members.
     */
    @PostMapping("/api/rounds/{roundId}/close")
    public RoundResult close(@PathVariable long roundId, Authentication authentication) {
        return roundService.close(roundId, authentication.getName());
    }

    /**
     * Sets the member's vote. {@code PUT}, because sending it again changes nothing. Responds
     * {@code 400} for a restaurant that is not in the round, {@code 409} once voting is closed
     * and {@code 429} for more than a burst of 10 votes followed by one per second.
     */
    @PutMapping("/api/rounds/{roundId}/vote")
    public VoteResult vote(
            @PathVariable long roundId, @Valid @RequestBody VoteRequest request, Authentication authentication) {
        return voteService.vote(roundId, request.restaurantId(), authentication.getName());
    }
}
