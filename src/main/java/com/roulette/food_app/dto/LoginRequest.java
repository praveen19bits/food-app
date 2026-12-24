package com.roulette.food_app.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotBlank(message = "Email is required")
                @Email(message = "Email must be valid")
                @Size(max = 191, message = "Email must be at most 191 characters")
                String email,
        @NotBlank(message = "Password is required") String password) {

    /** Masks the password: request bodies are logged with toString() at DEBUG level. */
    @Override
    public String toString() {
        return "LoginRequest[email=" + email + ", password=***]";
    }
}
