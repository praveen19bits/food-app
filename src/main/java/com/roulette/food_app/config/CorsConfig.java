package com.roulette.food_app.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration
public class CorsConfig {

    /**
     * The frontend (food-app-frontend) is a separately deployed app, so its origin
     * must be explicitly allowed with credentials for session cookies to work.
     * Locally, running the frontend through the Vite dev server's proxy (the
     * default) keeps requests same-origin and these rules don't apply; they only
     * matter when the frontend is opened directly, or in a deployed environment.
     * SecurityConfig applies them, ahead of its own checks.
     */
    @Bean
    public UrlBasedCorsConfigurationSource corsConfigurationSource(
            @Value("${VITE_PORT:5173}") int vitePort,
            @Value("${app.cors.allowed-origins:}") String allowedOrigins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(true);
        config.setAllowedOrigins(resolveAllowedOrigins(vitePort, allowedOrigins));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
        config.setExposedHeaders(List.of(CsrfTokenResponseHandler.HEADER_NAME, TraceIdFilter.HEADER_NAME));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }

    private List<String> resolveAllowedOrigins(int vitePort, String allowedOrigins) {
        List<String> origins = new ArrayList<>(List.of("http://localhost:" + vitePort));
        if (StringUtils.hasText(allowedOrigins)) {
            Arrays.stream(allowedOrigins.split(","))
                    .map(String::trim)
                    .filter(StringUtils::hasText)
                    .forEach(origins::add);
        }
        return origins;
    }
}
