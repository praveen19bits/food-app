package com.roulette.food_app.exception;

/** Thrown when a member tries something that only the group's owner may do. */
public class NotAllowedException extends RuntimeException {

    public NotAllowedException(String message) {
        super(message);
    }
}
