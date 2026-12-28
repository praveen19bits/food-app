package com.roulette.food_app.service;

import java.io.InputStream;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.roulette.food_app.config.PhotoProperties;
import com.roulette.food_app.exception.TemporarilyUnavailableException;

import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;

/** Stores photos in a bucket of an S3-compatible storage. */
@Component
public class S3PhotoStorage implements PhotoStorage {

    private static final Logger log = LoggerFactory.getLogger(S3PhotoStorage.class);

    private final S3Client s3;
    private final PhotoProperties.S3 properties;

    public S3PhotoStorage(S3Client s3, PhotoProperties properties) {
        this.s3 = s3;
        this.properties = properties.s3();
    }

    /** Creates the bucket for local development. The app also starts, and votes, without a storage. */
    @EventListener(ApplicationReadyEvent.class)
    void createBucketIfMissing() {
        if (!properties.createBucket()) {
            return;
        }
        try {
            s3.headBucket(request -> request.bucket(properties.bucket()));
        } catch (NoSuchBucketException e) {
            createBucket();
        } catch (SdkException e) {
            log.warn("Photo storage is not available: {}", e.getMessage());
        }
    }

    private void createBucket() {
        try {
            s3.createBucket(request -> request.bucket(properties.bucket()));
            log.info("Created photo bucket {}", properties.bucket());
        } catch (BucketAlreadyOwnedByYouException e) {
            log.info("Another server has just created photo bucket {}", properties.bucket());
        }
    }

    @Override
    public void put(String key, String contentType, InputStream content, long size) {
        call(() -> s3.putObject(
                request -> request.bucket(properties.bucket())
                        .key(key)
                        .contentType(contentType)
                        // For a CDN in front of the bucket. Keys are never reused.
                        .cacheControl("public, max-age=604800, immutable"),
                RequestBody.fromInputStream(content, size)));
    }

    @Override
    public StoredFile get(String key) {
        var object = call(() -> s3.getObject(request -> request.bucket(properties.bucket()).key(key)));
        return new StoredFile(object, object.response().contentLength());
    }

    @Override
    public void delete(String key) {
        call(() -> s3.deleteObject(request -> request.bucket(properties.bucket()).key(key)));
    }

    private static <T> T call(Supplier<T> request) {
        try {
            return request.get();
        } catch (SdkException e) {
            throw new TemporarilyUnavailableException("Photos are not available right now", e);
        }
    }
}
