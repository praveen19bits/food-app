package com.roulette.food_app.exception;

/** Thrown when something the app depends on is slow or down, and trying again later may work. */
public class TemporarilyUnavailableException extends RuntimeException {

    public TemporarilyUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
