package com.roulette.food_app.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;

import com.roulette.food_app.ApiIT;
import com.roulette.food_app.service.PhotoService;

class PhotoTests extends ApiIT {

    private static final int MB = 1024 * 1024;

    @Autowired
    private PhotoService photoService;

    private static byte[] image(String format, int width, int height) {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        graphics.setColor(Color.ORANGE);
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();
        var out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, format, out);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        return out.toByteArray();
    }

    /** A valid photo of exactly this size: decoders ignore what follows the image. */
    private static byte[] paddedTo(int size) {
        return Arrays.copyOf(image("jpg", 800, 600), size);
    }

    private Response upload(User user, long round, byte[] content) {
        var parts = new LinkedMultiValueMap<String, Object>();
        parts.add("file", new ByteArrayResource(content) {
            @Override
            public String getFilename() {
                return "lunch.jpg";
            }
        });
        var result = restTestClient
                .post()
                .uri("/api/rounds/{id}/photos", round)
                .header("Cookie", user.cookie() + "; XSRF-TOKEN=token")
                .header("X-XSRF-TOKEN", "token")
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(parts)
                .exchange()
                .expectBody()
                .returnResult();
        return new Response(result.getStatus(), jsonMapper.readTree(result.getResponseBody()), result.getResponseHeaders());
    }

    private org.springframework.test.web.servlet.client.EntityExchangeResult<byte[]> download(User user, String url) {
        return restTestClient.get().uri(url).header("Cookie", user.cookie()).exchange().expectBody().returnResult();
    }

    @Test
    void uploadedPhotoAppearsInThatRoundsFeedAsASmallPreview() throws IOException {
        Team team = team42();
        long round = openRound(team);
        byte[] original = image("jpg", 2000, 1000);

        Response uploaded = upload(team.ben(), round, original);

        assertThat(uploaded.status()).isEqualTo(HttpStatus.CREATED);
        var feed = ok(get(team.sam(), "/api/rounds/{id}/photos", round)).body();
        assertThat(feed.get("photos")).hasSize(1);
        assertThat(feed.get("removed").asBoolean()).isFalse();
        var photo = feed.at("/photos/0");
        assertThat(photo.get("uploadedBy").asString()).isEqualTo("Ben");

        var preview = download(team.sam(), photo.get("previewUrl").asString());
        assertThat(preview.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(preview.getResponseHeaders().getContentType()).isEqualTo(MediaType.IMAGE_JPEG);
        assertThat(preview.getResponseHeaders().getCacheControl()).contains("private").contains("max-age");
        assertThat(preview.getResponseBody().length).isLessThan(original.length);
        BufferedImage small = ImageIO.read(new ByteArrayInputStream(preview.getResponseBody()));
        assertThat(small.getWidth()).isEqualTo(480);
        assertThat(small.getHeight()).isEqualTo(240);

        assertThat(download(team.sam(), photo.get("url").asString()).getResponseBody()).isEqualTo(original);
    }

    @Test
    void pngIsAccepted() {
        Team team = team42();
        long round = openRound(team);

        ok(upload(team.ben(), round, image("png", 300, 300)));

        var photo = get(team.ben(), "/api/rounds/{id}/photos", round).body().at("/photos/0");
        assertThat(download(team.ben(), photo.get("url").asString()).getResponseHeaders().getContentType())
                .isEqualTo(MediaType.IMAGE_PNG);
    }

    @Test
    void photoOfExactly10MbIsAccepted() {
        Team team = team42();
        assertThat(upload(team.ben(), openRound(team), paddedTo(10 * MB)).status()).isEqualTo(HttpStatus.CREATED);
    }

    @Test
    void largerPhotoIsRejectedAndNotAdded() {
        Team team = team42();
        long round = openRound(team);

        for (int size : new int[] {10 * MB + 1, 15 * MB}) {
            Response rejected = upload(team.ben(), round, paddedTo(size));
            assertThat(rejected.status()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
            assertThat(rejected.detail()).isEqualTo("Photo is too large (max 10 MB)");
        }
        assertThat(get(team.ben(), "/api/rounds/{id}/photos", round).body().get("photos")).isEmpty();
    }

    @Test
    void otherFilesAreRejectedWhateverTheirName() throws IOException {
        Team team = team42();
        long round = openRound(team);

        for (byte[] content : new byte[][] {"<svg onload='alert(1)'/>".getBytes(), image("gif", 10, 10), {}}) {
            Response rejected = upload(team.ben(), round, content);
            assertThat(rejected.status()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(rejected.detail()).isEqualTo("Photo must be a JPEG or PNG image");
        }
    }

    @Test
    void photosAreHiddenFromOutsiders() {
        Team team = team42();
        long round = openRound(team);
        User eve = signup("Eve");
        ok(upload(team.ben(), round, image("jpg", 100, 100)));
        var photo = get(team.ben(), "/api/rounds/{id}/photos", round).body().at("/photos/0");

        assertThat(get(eve, "/api/rounds/{id}/photos", round).status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(upload(eve, round, image("jpg", 100, 100)).status()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(download(eve, photo.get("url").asString()).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(download(eve, photo.get("previewUrl").asString()).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void photosAreRemovedAfter90Days() {
        Team team = team42();
        long round = openRound(team);
        ok(upload(team.ben(), round, image("jpg", 100, 100)));
        ok(upload(team.ben(), round, image("jpg", 100, 100)));
        var photos = get(team.ben(), "/api/rounds/{id}/photos", round).body().get("photos");
        age(photos.at("/0/id").asLong(), 91);
        age(photos.at("/1/id").asLong(), 89);

        photoService.removeExpired();

        var feed = get(team.ben(), "/api/rounds/{id}/photos", round).body();
        assertThat(feed.get("photos")).hasSize(1);
        assertThat(feed.at("/photos/0/id")).isEqualTo(photos.at("/1/id"));
        assertThat(feed.get("removed").asBoolean()).isTrue();
        assertThat(download(team.ben(), photos.at("/0/url").asString()).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);

        age(photos.at("/1/id").asLong(), 91);
        photoService.removeExpired();

        feed = get(team.ben(), "/api/rounds/{id}/photos", round).body();
        assertThat(feed.get("photos")).isEmpty();
        assertThat(feed.get("removed").asBoolean()).isTrue();
        assertThat(jdbc.sql("SELECT count(*) FROM photo WHERE object_key IS NOT NULL").query(Long.class).single()).isZero();
    }

    private void age(long photo, int days) {
        jdbc.sql("UPDATE photo SET created_at = now() - make_interval(days => ?) WHERE id = ?")
                .params(days, photo)
                .update();
    }
}
