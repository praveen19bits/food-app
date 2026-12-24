package com.roulette.food_app.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.roulette.food_app.config.BoundedBCryptPasswordEncoder;

public record SignupRequest(
        @NotBlank(message = "Name is required")
                @Size(max = 100, message = "Name must be at most 100 characters")
                String name,
        @NotBlank(message = "Email is required")
                @Email(message = "Email must be valid")
                @Size(max = 191, message = "Email must be at most 191 characters")
                String email,
        @NotBlank(message = "Password is required")
                @Size(min = 8, message = "Password must be at least 8 characters")
                String password) {

    /** BCrypt cannot hash more than 72 bytes; @Size counts characters, so it can't express this. */
    @AssertTrue(message = "Password must be at most 72 bytes")
    boolean isPasswordWithinBcryptLimit() {
        return password == null || BoundedBCryptPasswordEncoder.isWithinLimit(password);
    }

    /** Masks the password: request bodies are logged with toString() at DEBUG level. */
    @Override
    public String toString() {
        return "SignupRequest[name=" + name + ", email=" + email + ", password=***]";
    }
}
