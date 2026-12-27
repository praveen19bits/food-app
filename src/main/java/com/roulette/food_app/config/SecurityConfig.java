package com.roulette.food_app.config;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.server.Cookie.SameSite;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.filter.ServerHttpObservationFilter;

/**
 * Secures the API: password hashing, session logins, CSRF protection, access rules and
 * logout (UC-001, UC-003). Logging in itself is done by {@code AuthController}.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BoundedBCryptPasswordEncoder();
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    @Bean
    public CsrfTokenRepository csrfTokenRepository(
            @Value("${server.servlet.session.cookie.same-site:Lax}") SameSite cookieSameSite,
            @Value("${server.servlet.session.cookie.secure:false}") boolean cookieSecure) {
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookieCustomizer(cookie -> cookie
                .sameSite(cookieSameSite.attributeValue())
                .secure(cookieSecure));
        return repository;
    }

    /**
     * Login and signup authenticate in AuthController rather than in a Spring Security
     * filter, so replacing the pre-login session ID and CSRF token has to be invoked
     * there explicitly.
     */
    @Bean
    public SessionAuthenticationStrategy sessionAuthenticationStrategy(CsrfTokenRepository csrfTokenRepository) {
        CsrfAuthenticationStrategy replaceCsrfToken = new CsrfAuthenticationStrategy(csrfTokenRepository);
        replaceCsrfToken.setRequestHandler(new CsrfTokenResponseHandler());
        return new CompositeSessionAuthenticationStrategy(
                List.of(new ChangeSessionIdAuthenticationStrategy(), replaceCsrfToken));
    }

    @Bean
    public AuthenticationManager authenticationManager(
            UserDetailsService userDetailsService, PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return new ProviderManager(provider);
    }

    /**
     * Defines which requests need a login, and handles logout. Everything under
     * {@code /api} requires a login except signing up, logging in and asking who is logged in.
     */
    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            SecurityContextRepository securityContextRepository,
            CsrfTokenRepository csrfTokenRepository)
            throws Exception {
        http.securityContext(context -> context.securityContextRepository(securityContextRepository))
                // Answers preflight requests, which carry no cookies, before the login check.
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokenRepository)
                        .csrfTokenRequestHandler(new CsrfTokenResponseHandler())
                        // Signup/login have no pre-existing session to forge a request
                        // against, so there is nothing for CSRF to protect there; every
                        // other mutating endpoint still requires the token.
                        .ignoringRequestMatchers("/api/auth/signup", "/api/auth/login"))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/signup", "/api/auth/login", "/api/auth/me", "/actuator/health/**")
                        .permitAll()
                        .requestMatchers("/api/**", "/actuator/**")
                        .authenticated()
                        // This is a pure API backend (the frontend is a separate,
                        // independently deployed app); there is nothing else to serve.
                        .anyRequest()
                        .denyAll())
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                // UC-003, FR-AUTH-03: POST /api/auth/logout deletes the session from Redis,
                // which ends it on every server, and Spring Session then removes its cookie.
                // The CSRF check stays on, so another site can't log a user out. A session
                // that has already ended gets the same 204: the user is logged out either way.
                .logout(logout -> logout.logoutUrl("/api/auth/logout")
                        // No controller handles it, so the metrics need to be told the route (UC-045).
                        .addLogoutHandler((request, response, authentication) -> ServerHttpObservationFilter
                                .findObservationContext(request)
                                .ifPresent(observed -> observed.setPathPattern("/api/auth/logout")))
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
                .exceptionHandling(ex -> ex.authenticationEntryPoint(
                        (request, response, authException) -> response.sendError(401, "Unauthorized")));
        return http.build();
    }
}
