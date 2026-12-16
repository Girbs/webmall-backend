package com.webmall.location.api;

import com.webmall.location.domain.LocationType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Create/update payload. {@code type} is honoured on create only (a location's type cannot change afterwards).
 * {@code version} is required on update (optimistic locking) and ignored on create.
 */
public record LocationRequest(
        @NotBlank @Size(max = 30) @Pattern(regexp = "[A-Za-z0-9_-]+", message = "letters, digits, - and _ only") String code,
        @NotBlank @Size(max = 150) String name,
        @NotNull LocationType type,
        Long parentId,
        @Email @Size(max = 254) String email,
        @Size(max = 40) String phone,
        @Size(max = 200) String addressLine1,
        @Size(max = 200) String addressLine2,
        @Size(max = 100) String city,
        @Size(max = 100) String region,
        @Size(max = 20) String postalCode,
        @Pattern(regexp = "[A-Z]{2}", message = "must be an ISO 3166 alpha-2 code") String country,
        @Size(max = 1000) String notes,
        @Valid List<OperatingHoursDto> operatingHours,
        Long version) {
}
