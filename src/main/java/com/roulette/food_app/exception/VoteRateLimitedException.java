package com.roulette.food_app.exception;

/** Thrown when a member votes faster than BR-15 allows. */
public class VoteRateLimitedException extends RuntimeException {

    public VoteRateLimitedException(String message) {
        super(message);
    }
}
