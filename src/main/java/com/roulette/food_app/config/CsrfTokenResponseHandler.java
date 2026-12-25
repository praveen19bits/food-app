package com.roulette.food_app.config;

import java.util.function.Supplier;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;

/**
 * Gives the frontend the CSRF token on every response, including one that rejects a wrong
 * token, so that the next attempt can succeed.
 *
 * <p>Resolving the token makes Spring Security write a new one to the XSRF-TOKEN cookie. The
 * response header carries the same value for a frontend on another host, which can't read
 * the API's cookies. Only the origins allowed in {@link CorsConfig} can read the header.
 */
public class CsrfTokenResponseHandler extends CsrfTokenRequestAttributeHandler {

    static final String HEADER_NAME = "X-XSRF-TOKEN";

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response, Supplier<CsrfToken> csrfToken) {
        super.handle(request, response, csrfToken);
        response.setHeader(HEADER_NAME, csrfToken.get().getToken());
    }
}
