package com.roulette.food_app.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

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
}
