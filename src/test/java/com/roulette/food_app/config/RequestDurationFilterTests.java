package com.roulette.food_app.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServer;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Runs a real Tomcat with a single thread, so that requests have to wait for each other. */
class RequestDurationFilterTests {

    private static final int PROCESSING_MS = 300;

    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final HttpClient client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private WebServer server;

    @BeforeEach
    void startTomcat() {
        RequestDurationFilter filter = new RequestDurationFilter(meters);
        TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory(0);
        filter.customize(factory);
        factory.addConnectorCustomizers(connector -> {
            connector.setProperty("maxThreads", "1");
            connector.setProperty("minSpareThreads", "1");
        });
        server = factory.getWebServer(context -> {
            context.addFilter("duration", filter).addMappingForUrlPatterns(null, false, "/*");
            context.addServlet("slow", new SlowServlet()).addMapping("/*");
        });
        server.start();
    }

    @AfterEach
    void stopTomcat() {
        client.close();
        server.stop();
    }

    @Test
    void theWaitForAThreadIsPartOfTheDuration() {
        List<CompletableFuture<HttpResponse<String>>> responses = IntStream.range(0, 3)
                .mapToObj(request -> client.sendAsync(request("/api/rounds"), HttpResponse.BodyHandlers.ofString()))
                .toList();

        assertThat(responses).allSatisfy(response -> assertThat(response.join().statusCode()).isEqualTo(200));
        assertThat(duration().count()).isEqualTo(3);
        // The last one waits for the other two, and is then processed itself
        assertThat(duration().max(TimeUnit.MILLISECONDS)).isGreaterThan(2.5 * PROCESSING_MS);
    }

    @Test
    void anEarlierRequestOfTheSameConnectionIsNotPartOfTheDuration() throws Exception {
        for (int request = 0; request < 3; request++) {
            client.send(request("/api/rounds"), HttpResponse.BodyHandlers.ofString());
        }

        assertThat(duration().count()).isEqualTo(3);
        assertThat(duration().max(TimeUnit.MILLISECONDS)).isBetween(0.9 * PROCESSING_MS, 1.9 * PROCESSING_MS);
    }

    @Test
    void healthChecksAreNotMeasured() throws Exception {
        client.send(request("/actuator/health"), HttpResponse.BodyHandlers.ofString());

        assertThat(duration().count()).isZero();
    }

    private Timer duration() {
        return meters.get("food.app.requests.duration").timer();
    }

    private HttpRequest request(String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + server.getPort() + path)).build();
    }

    private static class SlowServlet extends HttpServlet {

        @Override
        protected void doGet(HttpServletRequest request, HttpServletResponse response) {
            try {
                Thread.sleep(PROCESSING_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
