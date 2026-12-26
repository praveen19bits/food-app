package com.roulette.food_app.controller;

import java.time.Duration;
import java.util.List;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.session.security.web.authentication.SpringSessionRememberMeServices;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.roulette.food_app.dto.LoginRequest;
import com.roulette.food_app.dto.SignupRequest;
import com.roulette.food_app.dto.UserResponse;
import com.roulette.food_app.service.AppUserPrincipal;
import com.roulette.food_app.service.AuthService;
import com.roulette.food_app.service.BusinessMetrics;
import com.roulette.food_app.service.SignupCmd;
import com.roulette.food_app.service.UserResult;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final AuthenticationManager authenticationManager;
    private final SecurityContextRepository securityContextRepository;
    private final SessionAuthenticationStrategy sessionAuthenticationStrategy;
    private final BusinessMetrics metrics;
    private final Duration keptSessionTimeout;
    private final Duration browserSessionTimeout;

    public AuthController(
            AuthService authService,
            AuthenticationManager authenticationManager,
            SecurityContextRepository securityContextRepository,
            SessionAuthenticationStrategy sessionAuthenticationStrategy,
            BusinessMetrics metrics,
            @Value("${app.session.kept-timeout}") Duration keptSessionTimeout,
            @Value("${app.session.browser-timeout}") Duration browserSessionTimeout) {
        this.authService = authService;
        this.authenticationManager = authenticationManager;
        this.securityContextRepository = securityContextRepository;
        this.sessionAuthenticationStrategy = sessionAuthenticationStrategy;
        this.metrics = metrics;
        this.keptSessionTimeout = keptSessionTimeout;
        this.browserSessionTimeout = browserSessionTimeout;
    }

    @PostMapping("/signup")
    public ResponseEntity<UserResponse> signup(
            @Valid @RequestBody SignupRequest request, HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        UserResult result = authService.signup(new SignupCmd(request.name(), request.email(), request.password()));
        Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                result.email(), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
        establishSession(authentication, true, httpRequest, httpResponse);
        return ResponseEntity.status(HttpStatus.CREATED).body(UserResponse.from(result));
    }

    @PostMapping("/login")
    public ResponseEntity<UserResponse> login(
            @Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        Authentication authRequest =
                UsernamePasswordAuthenticationToken.unauthenticated(request.email(), request.password());
        Authentication authResult;
        try {
            authResult = authenticationManager.authenticate(authRequest);
        } catch (BadCredentialsException e) {
            metrics.loginFailed();
            throw e;
        }
        establishSession(authResult, request.keepLoggedIn(), httpRequest, httpResponse);
        metrics.loginSucceeded();
        UserResult result = ((AppUserPrincipal) authResult.getPrincipal()).toUserResult();
        return ResponseEntity.ok(UserResponse.from(result));
    }

    @GetMapping("/me")
    public ResponseEntity<UserResponse> me(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        UserResult result = authService.getByEmail(authentication.getName());
        return ResponseEntity.ok(UserResponse.from(result));
    }

    /**
     * Logs the user in on a new session ID.
     *
     * <p>How long the login lasts is decided by the server-side timeout, which restarts on
     * every request. A kept session's cookie is deliberately given a far longer life:
     * it is only sent at login, so one that matched the timeout would sign out an active user.
     *
     * @param keepLoggedIn whether the login survives closing the browser
     */
    private void establishSession(
            Authentication authentication,
            boolean keepLoggedIn,
            HttpServletRequest request,
            HttpServletResponse response) {
        sessionAuthenticationStrategy.onAuthentication(authentication, request, response);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        Duration timeout = keepLoggedIn ? keptSessionTimeout : browserSessionTimeout;
        request.getSession().setMaxInactiveInterval(Math.toIntExact(timeout.toSeconds()));
        if (keepLoggedIn) {
            // Tells Spring Session's cookie serializer to write a persistent cookie.
            request.setAttribute(SpringSessionRememberMeServices.REMEMBER_ME_LOGIN_ATTR, true);
        }
    }
}
