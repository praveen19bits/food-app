package com.roulette.food_app.service;

import java.net.URI;
import java.time.Duration;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import com.roulette.food_app.config.PhotoProperties;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class S3PhotoStorageTests {

    private final S3Client s3 = mock(S3Client.class);
    private final S3PhotoStorage storage = new S3PhotoStorage(s3, new PhotoProperties(
            Duration.ofDays(90), "",
            new PhotoProperties.S3(URI.create("http://localhost"), "us-east-1", "photos", "key", "secret", true)));

    /** Two servers that start together both find no bucket, and only one can create it. */
    @Test
    void startsWhenAnotherServerCreatesTheBucketFirst() {
        when(s3.headBucket(anyHeadBucket())).thenThrow(NoSuchBucketException.builder().build());
        when(s3.createBucket(anyCreateBucket())).thenThrow(BucketAlreadyOwnedByYouException.builder().build());

        assertThatCode(storage::createBucketIfMissing).doesNotThrowAnyException();

        verify(s3).createBucket(anyCreateBucket());
    }

    private static Consumer<HeadBucketRequest.Builder> anyHeadBucket() {
        return any();
    }

    private static Consumer<CreateBucketRequest.Builder> anyCreateBucket() {
        return any();
    }
}
