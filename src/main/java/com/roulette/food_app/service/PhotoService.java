package com.roulette.food_app.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import com.roulette.food_app.config.PhotoProperties;
import com.roulette.food_app.entity.PhotoEntity;
import com.roulette.food_app.exception.InvalidRequestException;
import com.roulette.food_app.exception.ResourceNotFoundException;
import com.roulette.food_app.exception.TemporarilyUnavailableException;
import com.roulette.food_app.repository.PhotoRepository;
import com.roulette.food_app.repository.RoundRepository;
import com.roulette.food_app.repository.UserRepository;

/**
 * Adds photos to rounds, shows them, and removes them after 90 days (UC-033 to UC-037, BR-14).
 *
 * <p>No method holds a database transaction while it talks to the photo storage, which can be
 * slow. Files are written before the row that refers to them and deleted before the row is
 * updated, so a row never promises files that were not stored.
 */
@Service
public class PhotoService {

    private static final Logger log = LoggerFactory.getLogger(PhotoService.class);

    private static final int PAGE_SIZE = 60;
    private static final int REMOVAL_BATCH_SIZE = 100;

    private final GroupAccess access;
    private final PhotoRepository photoRepository;
    private final RoundRepository roundRepository;
    private final UserRepository userRepository;
    private final PhotoStorage storage;
    private final PhotoProperties properties;
    private final Clock clock;
    private final BusinessMetrics metrics;

    public PhotoService(
            GroupAccess access,
            PhotoRepository photoRepository,
            RoundRepository roundRepository,
            UserRepository userRepository,
            PhotoStorage storage,
            PhotoProperties properties,
            Clock clock,
            BusinessMetrics metrics) {
        this.access = access;
        this.photoRepository = photoRepository;
        this.roundRepository = roundRepository;
        this.userRepository = userRepository;
        this.storage = storage;
        this.properties = properties;
        this.clock = clock;
        this.metrics = metrics;
    }

    /** A photo file to send to a member. The receiver must close the content. */
    public record Download(String contentType, PhotoStorage.StoredFile file) {
    }

    /**
     * Stores a photo and its preview. The size limit has been checked before (UC-036).
     *
     * @throws ResourceNotFoundException if the round does not exist or the user is not in its group
     * @throws InvalidRequestException if the file is not a JPEG or PNG image
     * @throws TemporarilyUnavailableException if the storage can't be reached
     */
    public PhotoFeed.Photo upload(long roundId, String userEmail, MultipartFile file) throws IOException {
        GroupMember member = access.requireRoundMember(roundId, userEmail);
        PhotoImage image = PhotoImage.read(file);

        // Random, because with a CDN whoever knows the address can open the photo.
        String name = UUID.randomUUID().toString();
        String objectKey = "photos/" + name;
        String previewKey = "previews/" + name;
        PhotoEntity photo;
        try {
            try (InputStream content = file.getInputStream()) {
                storage.put(objectKey, image.contentType(), content, file.getSize());
            }
            byte[] preview = image.preview();
            storage.put(previewKey, PhotoImage.PREVIEW_CONTENT_TYPE, new ByteArrayInputStream(preview), preview.length);
            photo = photoRepository.save(new PhotoEntity(
                    roundRepository.getReferenceById(roundId),
                    userRepository.findById(member.userId()).orElseThrow(),
                    objectKey,
                    previewKey,
                    image.contentType(),
                    (int) file.getSize()));
        } catch (IOException | RuntimeException e) {
            deleteUnused(objectKey, previewKey);
            throw e;
        }
        metrics.photoUploaded(file.getSize());
        return toPhoto(photo);
    }

    /**
     * Returns the round's photos, newest first.
     *
     * @param before only photos with a lower ID; {@code null} for the newest
     * @throws ResourceNotFoundException if the round does not exist or the user is not in its group
     */
    public PhotoFeed feed(long roundId, String userEmail, Long before) {
        access.requireRoundMember(roundId, userEmail);
        // One more than a page, to know whether there is another one.
        List<PhotoFeed.Photo> photos = photoRepository
                .findByRoundIdAndRemovedAtIsNullAndIdLessThanOrderByIdDesc(
                        roundId, before == null ? Long.MAX_VALUE : before, Limit.of(PAGE_SIZE + 1))
                .stream()
                .map(this::toPhoto)
                .toList();
        boolean removed = photoRepository.existsByRoundIdAndRemovedAtIsNotNull(roundId);
        if (photos.size() <= PAGE_SIZE) {
            return new PhotoFeed(photos, removed, null);
        }
        List<PhotoFeed.Photo> page = photos.subList(0, PAGE_SIZE);
        return new PhotoFeed(page, removed, page.getLast().id());
    }

    /**
     * Opens a photo, or its preview, for a member of the round's group.
     *
     * @throws ResourceNotFoundException if there is no such photo, it has been removed, or the
     *         user is not in its group
     * @throws TemporarilyUnavailableException if the storage can't be reached
     */
    public Download download(long photoId, String userEmail, boolean preview) {
        PhotoEntity photo = photoRepository
                .findByIdAndRemovedAtIsNull(photoId)
                .orElseThrow(() -> new ResourceNotFoundException("Photo not found"));
        access.requireRoundMember(photo.getRound().getId(), userEmail);
        return preview
                ? new Download(PhotoImage.PREVIEW_CONTENT_TYPE, storage.get(photo.getPreviewKey()))
                : new Download(photo.getContentType(), storage.get(photo.getObjectKey()));
    }

    /**
     * Deletes the files of all photos that are older than the retention period.
     *
     * <p>Continues where it stopped if it is interrupted. Several servers may run it at the
     * same time, because deleting a file twice does no harm.
     */
    public void removeExpired() {
        List<PhotoEntity> expired;
        do {
            expired = photoRepository.findByRemovedAtIsNullAndCreatedAtBeforeOrderByCreatedAt(
                    clock.instant().minus(properties.retention()), Limit.of(REMOVAL_BATCH_SIZE));
            for (PhotoEntity photo : expired) {
                storage.delete(photo.getPreviewKey());
                storage.delete(photo.getObjectKey());
                photo.markRemoved(clock.instant());
                photoRepository.save(photo);
            }
            if (!expired.isEmpty()) {
                log.info("Removed {} photos older than {} days", expired.size(), properties.retention().toDays());
            }
        } while (expired.size() == REMOVAL_BATCH_SIZE);
    }

    private void deleteUnused(String... keys) {
        for (String key : keys) {
            try {
                storage.delete(key);
            } catch (RuntimeException e) {
                log.warn("Could not delete unused photo file {}", key);
            }
        }
    }

    private PhotoFeed.Photo toPhoto(PhotoEntity photo) {
        String previewUrl;
        String url;
        if (StringUtils.hasText(properties.publicBaseUrl())) {
            previewUrl = properties.publicBaseUrl() + "/" + photo.getPreviewKey();
            url = properties.publicBaseUrl() + "/" + photo.getObjectKey();
        } else {
            previewUrl = "/api/photos/" + photo.getId() + "/preview";
            url = "/api/photos/" + photo.getId();
        }
        return new PhotoFeed.Photo(photo.getId(), photo.getUser().getName(), photo.getCreatedAt(), previewUrl, url);
    }
}
