package com.roulette.food_app.service;

import java.io.InputStream;

import com.roulette.food_app.exception.TemporarilyUnavailableException;

/**
 * Keeps the photo files, outside the database. Every method throws
 * {@link TemporarilyUnavailableException} if the storage can't be reached.
 */
public interface PhotoStorage {

    /** @param content closed by the caller */
    void put(String key, String contentType, InputStream content, long size);

    /** Returns a stored file, whose content the caller must close. The file must exist. */
    StoredFile get(String key);

    /** Does nothing if there is no such file. */
    void delete(String key);

    record StoredFile(InputStream content, long size) {
    }
}
