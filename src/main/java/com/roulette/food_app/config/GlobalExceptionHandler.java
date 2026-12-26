package com.roulette.food_app.config;

import java.time.Instant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.roulette.food_app.exception.ConflictException;
import com.roulette.food_app.exception.EmailAlreadyExistsException;
import com.roulette.food_app.exception.InvalidRequestException;
import com.roulette.food_app.exception.NotAllowedException;
import com.roulette.food_app.exception.ResourceNotFoundException;
import com.roulette.food_app.exception.TemporarilyUnavailableException;
import com.roulette.food_app.exception.VoteRateLimitedException;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR;
import static org.springframework.http.HttpStatus.NOT_FOUND;
import static org.springframework.http.HttpStatus.CONTENT_TOO_LARGE;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;
import static org.springframework.http.HttpStatus.TOO_MANY_REQUESTS;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @Override
    public ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        // ex.getMessage() contains the rejected values, which can include a password,
        // so it must not reach the logs or the response.
        var errors = ex.getAllErrors().stream()
                .map(DefaultMessageSourceResolvable::getDefaultMessage)
                .toList();
        log.info("Validation error: {}", errors);

        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(BAD_REQUEST, String.join("; ", errors));
        problemDetail.setTitle("Validation Error");
        problemDetail.setProperty("errors", errors);
        problemDetail.setProperty("timestamp", Instant.now());
        return ResponseEntity.status(BAD_REQUEST).body(problemDetail);
    }

    @ExceptionHandler(EmailAlreadyExistsException.class)
    public ProblemDetail handle(EmailAlreadyExistsException e) {
        log.info("Signup conflict: {}", e.getMessage());
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(CONFLICT, e.getMessage());
        problemDetail.setTitle("Email Already Registered");
        problemDetail.setProperty("timestamp", Instant.now());
        return problemDetail;
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ProblemDetail handle(BadCredentialsException e) {
        log.info("Failed login attempt");
        ProblemDetail problemDetail =
                ProblemDetail.forStatusAndDetail(UNAUTHORIZED, "Invalid email or password");
        problemDetail.setTitle("Authentication Failed");
        problemDetail.setProperty("timestamp", Instant.now());
        return problemDetail;
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    public ProblemDetail handle(ResourceNotFoundException e) {
        log.warn("Resource not found", e);
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(NOT_FOUND, e.getMessage());
        problemDetail.setTitle("Resource Not Found");
        problemDetail.setProperty("timestamp", Instant.now());
        return problemDetail;
    }

    /** The upload exceeds {@code spring.servlet.multipart.max-file-size} (UC-036, BR-14). */
    @Override
    protected ResponseEntity<Object> handleMaxUploadSizeExceededException(
            MaxUploadSizeExceededException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return ResponseEntity.status(CONTENT_TOO_LARGE)
                .body(problem(CONTENT_TOO_LARGE, "Photo Too Large", "Photo is too large (max 10 MB)"));
    }

    @ExceptionHandler(NotAllowedException.class)
    public ProblemDetail handle(NotAllowedException e) {
        return problem(FORBIDDEN, "Not Allowed", e.getMessage());
    }

    @ExceptionHandler(ConflictException.class)
    public ProblemDetail handle(ConflictException e) {
        return problem(CONFLICT, "Conflict", e.getMessage());
    }

    @ExceptionHandler(InvalidRequestException.class)
    public ProblemDetail handle(InvalidRequestException e) {
        return problem(BAD_REQUEST, "Invalid Request", e.getMessage());
    }

    @ExceptionHandler(VoteRateLimitedException.class)
    public ResponseEntity<ProblemDetail> handle(VoteRateLimitedException e) {
        // Not logged: a flood would otherwise fill the log. The request metrics count the 429s.
        return ResponseEntity.status(TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, "1")
                .body(problem(TOO_MANY_REQUESTS, "Too Many Votes", e.getMessage()));
    }

    @ExceptionHandler(TemporarilyUnavailableException.class)
    public ProblemDetail handle(TemporarilyUnavailableException e) {
        log.warn("{}: {}", e.getMessage(), String.valueOf(e.getCause()));
        return problem(SERVICE_UNAVAILABLE, "Temporarily Unavailable", e.getMessage());
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(status, detail);
        problemDetail.setTitle(title);
        problemDetail.setProperty("timestamp", Instant.now());
        return problemDetail;
    }

    @ExceptionHandler(Exception.class)
    ProblemDetail handleUnexpected(Exception e) {
        log.error("Unexpected exception occurred", e);

        ProblemDetail problemDetail =
                ProblemDetail.forStatusAndDetail(INTERNAL_SERVER_ERROR, "An unexpected error occurred");
        problemDetail.setProperty("timestamp", Instant.now());
        return problemDetail;
    }
}
