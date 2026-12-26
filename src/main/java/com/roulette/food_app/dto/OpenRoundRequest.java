package com.roulette.food_app.dto;

import java.time.LocalTime;

import org.springframework.util.StringUtils;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * @param closingTime time of day in the group's time zone, e.g. {@code 12:15}, which is also
 *        the default (BR-03)
 * @param title optional
 */
public record OpenRoundRequest(
        LocalTime closingTime,
        @Size(max = 100, message = "Title must be at most 100 characters")
                @Pattern(regexp = "\\P{Cntrl}*", message = "Title must not contain control characters")
                String title) {

    public OpenRoundRequest {
        title = StringUtils.hasText(title) ? title.trim() : null;
    }
}
