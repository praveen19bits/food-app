package com.roulette.food_app.service;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.Semaphore;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

import org.springframework.core.io.InputStreamSource;

import com.roulette.food_app.exception.InvalidRequestException;

import net.coobird.thumbnailator.Thumbnails;

/**
 * An uploaded file that has been recognized as a photo, with its preview.
 *
 * @param contentType found by looking into the file; neither its name nor what the browser
 *        says about it can be trusted
 */
record PhotoImage(String contentType, byte[] preview) {

    static final String PREVIEW_CONTENT_TYPE = "image/jpeg";

    /** Longest side in pixels: sharp in a grid on a phone, at about 30 kB (UC-034). */
    private static final int PREVIEW_SIZE = 480;

    /**
     * A small file can unpack to an enormous image, which would use up the server's memory.
     * Phones take photos of up to about 50 million pixels.
     */
    private static final long MAX_PIXELS = 50_000_000;

    /** An unpacked photo takes up to 200 MB, so only this many are processed at once. */
    private static final Semaphore PROCESSING = new Semaphore(2, true);

    private static final Map<String, String> CONTENT_TYPES = Map.of("jpeg", "image/jpeg", "png", "image/png");

    /** @throws InvalidRequestException if the file is not a readable JPEG or PNG image */
    static PhotoImage read(InputStreamSource file) throws IOException {
        Header header;
        try (InputStream in = file.getInputStream(); ImageInputStream image = ImageIO.createImageInputStream(in)) {
            header = Header.read(image);
        } catch (IOException | RuntimeException e) {
            throw notAPhoto();
        }
        if (header == null || !CONTENT_TYPES.containsKey(header.format())) {
            throw notAPhoto();
        }
        if ((long) header.width() * header.height() > MAX_PIXELS) {
            throw new InvalidRequestException("Photo must have at most 50 megapixels");
        }

        PROCESSING.acquireUninterruptibly();
        try (InputStream in = file.getInputStream()) {
            var preview = new ByteArrayOutputStream();
            // A smaller photo keeps its size.
            int size = Math.min(PREVIEW_SIZE, Math.max(header.width(), header.height()));
            Thumbnails.of(in)
                    .size(size, size)
                    .imageType(BufferedImage.TYPE_INT_RGB)
                    .outputFormat("jpg")
                    .outputQuality(0.8)
                    .toOutputStream(preview);
            return new PhotoImage(CONTENT_TYPES.get(header.format()), preview.toByteArray());
        } catch (IOException | RuntimeException e) {
            // The decoders throw many kinds of exceptions for damaged files.
            throw notAPhoto();
        } finally {
            PROCESSING.release();
        }
    }

    private static InvalidRequestException notAPhoto() {
        return new InvalidRequestException("Photo must be a JPEG or PNG image");
    }

    private record Header(String format, int width, int height) {

        /** Reads only the start of the file. Returns {@code null} if no decoder recognizes it. */
        static Header read(ImageInputStream image) throws IOException {
            var readers = ImageIO.getImageReaders(image);
            if (!readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(image);
                return new Header(reader.getFormatName().toLowerCase(), reader.getWidth(0), reader.getHeight(0));
            } finally {
                reader.dispose();
            }
        }
    }
}
