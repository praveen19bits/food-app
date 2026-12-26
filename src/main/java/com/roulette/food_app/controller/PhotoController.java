package com.roulette.food_app.controller;

import java.io.IOException;
import java.time.Duration;

import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.roulette.food_app.service.PhotoFeed;
import com.roulette.food_app.service.PhotoService;

/**
 * HTTP API for lunch photos (UC-033 to UC-037).
 *
 * <p>Every endpoint responds {@code 404} to users who are not in the group, and {@code 503} if
 * the photo storage can't be reached.
 */
@RestController
public class PhotoController {

    private final PhotoService photoService;

    public PhotoController(PhotoService photoService) {
        this.photoService = photoService;
    }

    /**
     * Adds a photo, sent as the form field {@code file}. Responds {@code 201}, {@code 400} if
     * it is not a JPEG or PNG image and {@code 413} if it is over 10 MB.
     */
    @PostMapping("/api/rounds/{roundId}/photos")
    @ResponseStatus(HttpStatus.CREATED)
    public PhotoFeed.Photo upload(
            @PathVariable long roundId, @RequestParam MultipartFile file, Authentication authentication)
            throws IOException {
        return photoService.upload(roundId, authentication.getName(), file);
    }

    /** Lists a round's photos, 60 at a time, newest first. */
    @GetMapping("/api/rounds/{roundId}/photos")
    public PhotoFeed feed(
            @PathVariable long roundId, @RequestParam(required = false) Long before, Authentication authentication) {
        return photoService.feed(roundId, authentication.getName(), before);
    }

    @GetMapping("/api/photos/{photoId}")
    public ResponseEntity<Resource> photo(@PathVariable long photoId, Authentication authentication) {
        return toResponse(photoService.download(photoId, authentication.getName(), false));
    }

    @GetMapping("/api/photos/{photoId}/preview")
    public ResponseEntity<Resource> preview(@PathVariable long photoId, Authentication authentication) {
        return toResponse(photoService.download(photoId, authentication.getName(), true));
    }

    private static ResponseEntity<Resource> toResponse(PhotoService.Download download) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(download.contentType()))
                .contentLength(download.file().size())
                // Photos never change. Private, because only members may see them.
                .cacheControl(CacheControl.maxAge(Duration.ofDays(7)).cachePrivate().immutable())
                .body(new InputStreamResource(download.file().content()));
    }
}
