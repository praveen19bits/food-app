package com.roulette.food_app.exception;

/** Thrown when a request is valid but no longer fits the current state, e.g. a vote after the close. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
