package com.roulette.food_app.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.SerializationException;

/**
 * Customizes the HTTP sessions that Spring Session keeps in Redis, where every server
 * instance can read them (UC-002, FR-AUTH-02).
 */
@Configuration
public class SessionConfig {

    private static final Logger log = LoggerFactory.getLogger(SessionConfig.class);

    /**
     * Replaces the default serializer for session attributes; Spring Session finds it by
     * this exact bean name.
     *
     * <p>Sessions outlive deployments, so one can hold a class whose serialized form has
     * since changed, for example after a Spring Security upgrade. The default serializer
     * would then fail every request that sends that session's cookie with a 500. Dropping
     * the unreadable attribute instead means the user only has to log in again.
     */
    @Bean
    public RedisSerializer<Object> springSessionDefaultRedisSerializer() {
        RedisSerializer<Object> delegate = RedisSerializer.java(getClass().getClassLoader());
        return new RedisSerializer<>() {
            @Override
            public byte[] serialize(Object value) {
                return delegate.serialize(value);
            }

            @Override
            public Object deserialize(byte[] bytes) {
                try {
                    return delegate.deserialize(bytes);
                } catch (SerializationException e) {
                    log.warn("Ignoring a session attribute that can no longer be read", e);
                    return null;
                }
            }
        };
    }
}
