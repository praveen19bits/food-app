package com.roulette.food_app.config;

import java.nio.charset.StandardCharsets;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * BCrypt only uses the first 72 bytes of a password. The standard encoder refuses to
 * encode a longer one but ignores the excess when matching, so a wrong password that
 * merely starts with a correct 72-byte one would be accepted. This one rejects it.
 */
public class BoundedBCryptPasswordEncoder extends BCryptPasswordEncoder {

    private static final int MAX_BYTES = 72;

    public static boolean isWithinLimit(String rawPassword) {
        return rawPassword.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
    }

    @Override
    protected boolean matchesNonNull(String rawPassword, String encodedPassword) {
        return isWithinLimit(rawPassword) && super.matchesNonNull(rawPassword, encodedPassword);
    }
}
