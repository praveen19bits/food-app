package com.roulette.food_app.service;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Limits how fast one member can vote: 10 votes at once, then one per second (UC-040, BR-15).
 *
 * <p>The count is in Redis, so it holds across all servers. Each member has their own, so a
 * flood only slows down the member who sends it (UC-043).
 */
@Component
public class VoteRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(VoteRateLimiter.class);

    static final String KEY_PREFIX = "food-app:vote-limit:";

    private static final int BURST = 10;
    private static final int MILLIS_PER_VOTE = 1000;

    /**
     * Stores one number per member: the time at which their allowance is full again. Each vote
     * moves it one second ahead, and it may be at most 10 seconds ahead. The key expires when
     * the allowance is full. As a script, reading and writing can't be interleaved with
     * another vote of the same member.
     */
    private static final RedisScript<Boolean> TRY_ACQUIRE = RedisScript.of("""
            local time = redis.call('TIME')
            local now = time[1] * 1000 + math.floor(time[2] / 1000)
            local full = math.max(tonumber(redis.call('GET', KEYS[1]) or now), now) + tonumber(ARGV[2])
            if full - now > ARGV[1] * ARGV[2] then
                return false
            end
            redis.call('SET', KEYS[1], string.format('%.0f', full), 'PX', full - now)
            return true
            """, Boolean.class);

    private final StringRedisTemplate redis;

    public VoteRateLimiter(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Uses up one vote of the member's allowance, or returns {@code false} if none is left. */
    public boolean tryAcquire(String userEmail) {
        try {
            return Boolean.TRUE.equals(redis.execute(
                    TRY_ACQUIRE,
                    List.of(KEY_PREFIX + userEmail),
                    String.valueOf(BURST),
                    String.valueOf(MILLIS_PER_VOTE)));
        } catch (DataAccessException e) {
            // The limit protects against abuse. Without it a vote is still counted only once,
            // so voting goes on.
            log.warn("Vote rate limit is not available", e);
            return true;
        }
    }
}
