package com.roulette.food_app.service;

import java.time.Instant;
import java.util.List;

/**
 * One page of a round's photos, newest first (UC-034).
 *
 * @param removed whether the round had photos that are no longer kept (UC-037)
 * @param nextBefore the photo ID to ask for to get the next page, or {@code null} on the last one
 */
public record PhotoFeed(List<Photo> photos, boolean removed, Long nextBefore) {

    /**
     * @param url full photo, to be loaded only when a member opens it
     * @param previewUrl small version for the grid. Both are paths on this server, or
     *        complete addresses if a CDN is configured.
     */
    public record Photo(long id, String uploadedBy, Instant uploadedAt, String previewUrl, String url) {
    }
}
