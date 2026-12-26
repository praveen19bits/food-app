package com.roulette.food_app.service;

/** Delivers one message to one member's device. */
public interface NotificationSender {

    /**
     * Sends the message, or throws any exception if it could not be delivered. The caller then
     * tries again later.
     *
     * @param roundId together with {@code userId} identifies the message, so that a provider
     *        can recognize a repeated one
     */
    void send(long roundId, long userId, String message);
}
