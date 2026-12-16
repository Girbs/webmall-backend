package com.webmall.location.api;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.time.LocalTime;

/** One day of opening hours; when {@code closed} the times are ignored. */
public record OperatingHoursDto(@Min(1) @Max(7) int dayOfWeek, boolean closed, LocalTime opensAt,
                                LocalTime closesAt) {
}
