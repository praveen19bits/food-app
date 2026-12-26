package com.roulette.food_app.dto;

import java.time.ZoneId;
import java.util.Set;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * @param timeZone IANA name of the zone the group eats lunch in, e.g. {@code Asia/Kolkata}
 */
public record CreateGroupRequest(
        @NotBlank(message = "Group name is required")
                @Size(max = 100, message = "Group name must be at most 100 characters")
                // PostgreSQL cannot store a NUL character, so it would fail as a server error.
                @Pattern(regexp = "\\P{Cntrl}*", message = "Group name must not contain control characters")
                String name,
        @NotBlank(message = "Time zone is required") String timeZone) {

    private static final Set<String> KNOWN_TIME_ZONES = Set.copyOf(ZoneId.getAvailableZoneIds());

    /**
     * Accepts names only. {@code ZoneId.of} would also accept an offset such as {@code +01:00},
     * which has no daylight saving time, so the default closing time of 12:15 (BR-03) would be
     * an hour off for half the year.
     */
    @AssertTrue(message = "Time zone must be a known name, such as Asia/Kolkata")
    boolean isTimeZoneKnown() {
        // A missing time zone is already reported by @NotBlank.
        return timeZone == null || timeZone.isBlank() || KNOWN_TIME_ZONES.contains(timeZone);
    }
}
