package com.roulette.food_app.config;

import java.net.URI;
import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where photos are stored and for how long.
 *
 * @param retention how long photos are kept (BR-14)
 * @param publicBaseUrl address of a CDN in front of the bucket. If empty, the app serves
 *        the photos itself.
 */
@ConfigurationProperties("app.photos")
public record PhotoProperties(Duration retention, String publicBaseUrl, S3 s3) {

    /** @param createBucket whether to create the bucket at startup if it is missing */
    public record S3(
            URI endpoint, String region, String bucket, String accessKey, String secretKey, boolean createBucket) {

        /** Hides the secret: records print all their fields. */
        @Override
        public String toString() {
            return "S3[endpoint=" + endpoint + ", region=" + region + ", bucket=" + bucket + "]";
        }
    }
}
