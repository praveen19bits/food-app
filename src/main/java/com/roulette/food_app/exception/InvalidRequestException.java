package com.roulette.food_app.exception;

/** Thrown for input that can only be checked against stored data, such as a restaurant that is not in the round. */
public class InvalidRequestException extends RuntimeException {

    public InvalidRequestException(String message) {
        super(message);
    }
}
