package com.roulette.food_app.dto;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.util.StringUtils;

import com.roulette.food_app.entity.OpeningSlot;
import com.roulette.food_app.service.RestaurantCmd;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Everything but the name is optional. */
public record RestaurantRequest(
        @NotBlank(message = "Restaurant name is required")
                @Size(max = 100, message = "Restaurant name must be at most 100 characters")
                @Pattern(regexp = NO_CONTROL_CHARACTERS, message = "Restaurant name must not contain control characters")
                String name,
        @Size(max = 50, message = "Cuisine must be at most 50 characters")
                @Pattern(regexp = NO_CONTROL_CHARACTERS, message = "Cuisine must not contain control characters")
                String cuisine,
        @DecimalMin(value = "0", message = RATING_MESSAGE)
                @DecimalMax(value = "5", message = RATING_MESSAGE)
                @Digits(integer = 1, fraction = 1, message = RATING_MESSAGE)
                BigDecimal rating,
        @Size(max = 21, message = "There must be at most 21 opening hours")
                List<@Valid @NotNull(message = "Opening hours must not be empty") OpeningHours> openingHours,
        @Size(max = 100, message = "There must be at most 100 menu items")
                List<
                                @NotBlank(message = "Menu items must not be blank")
                                @Size(max = 100, message = "Menu items must be at most 100 characters")
                                @Pattern(
                                        regexp = NO_CONTROL_CHARACTERS,
                                        message = "Menu items must not contain control characters")
                                String>
                        menu) {

    // PostgreSQL cannot store a NUL character, so it would fail as a server error.
    private static final String NO_CONTROL_CHARACTERS = "\\P{Cntrl}*";
    private static final String RATING_MESSAGE = "Rating must be between 0 and 5, with at most one decimal";

    public RestaurantRequest {
        openingHours = openingHours == null ? List.of() : openingHours;
        menu = menu == null ? List.of() : menu;
    }

    /** @param closesAt a time before {@code opensAt} means after midnight */
    public record OpeningHours(
            @Min(value = 1, message = DAY_MESSAGE) @Max(value = 7, message = DAY_MESSAGE) int dayOfWeek,
            @NotNull(message = "Opening time is required") LocalTime opensAt,
            @NotNull(message = "Closing time is required") LocalTime closesAt) {

        private static final String DAY_MESSAGE = "Day of week must be between 1 (Monday) and 7 (Sunday)";

        private OpeningSlot slot() {
            return new OpeningSlot((short) dayOfWeek, opensAt);
        }
    }

    @AssertTrue(message = "Opening hours must not start twice at the same time")
    boolean isOpeningHoursDistinct() {
        Set<OpeningSlot> slots = new HashSet<>();
        return openingHours.stream().allMatch(hours -> hours == null || slots.add(hours.slot()));
    }

    /** Call only on a valid request. */
    public RestaurantCmd toCmd() {
        Map<OpeningSlot, LocalTime> closesAtBySlot = new HashMap<>();
        openingHours.forEach(hours -> closesAtBySlot.put(hours.slot(), hours.closesAt()));
        return new RestaurantCmd(
                name.trim(),
                StringUtils.hasText(cuisine) ? cuisine.trim() : null,
                rating,
                closesAtBySlot,
                menu.stream().map(String::trim).toList());
    }
}
