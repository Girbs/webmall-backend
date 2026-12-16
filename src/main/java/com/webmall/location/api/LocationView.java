package com.webmall.location.api;

import com.webmall.location.domain.LocationType;

import java.time.Instant;
import java.util.List;

public record LocationView(Long id, Long parentId, String code, String name, LocationType type,
                           boolean defaultLocation, boolean active, String email, String phone,
                           String addressLine1, String addressLine2, String city, String region,
                           String postalCode, String country, String notes,
                           List<OperatingHoursDto> operatingHours, Instant createdAt, Instant updatedAt,
                           Long version) {
}
