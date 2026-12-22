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
import org.springframework.web.filter.CorsFilter;

@Configuration
public class CorsConfig {

    /**
     * The frontend (food-app-frontend) is a separately deployed app, so its origin
     * must be explicitly allowed with credentials for session cookies to work.
     * Locally, running the frontend through the Vite dev server's proxy (the
     * default) keeps requests same-origin and this filter is never hit; it only
     * matters when the frontend is opened directly, or in a deployed environment.
     */
    @Bean
    public CorsFilter corsFilter(
            @Value("${VITE_PORT:5173}") int vitePort,
            @Value("${app.cors.allowed-origins:}") String allowedOrigins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(true);
        config.setAllowedOrigins(resolveAllowedOrigins(vitePort, allowedOrigins));
        config.setAllowedHeaders(List.of("*"));
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return new CorsFilter(source);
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
