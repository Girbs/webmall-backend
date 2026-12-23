package com.webmall.branch.api;

import com.webmall.branch.domain.BranchType;
import com.webmall.shared.domain.RecordStatus;

import java.time.Instant;
import java.util.List;

public record BranchView(Long id, String code, String name, BranchType type, boolean defaultBranch,
                         RecordStatus status, String email, String phone, String addressLine1, String addressLine2,
                         String city, String region, String postalCode, String country, String notes,
                         List<OperatingHoursDto> operatingHours, Instant createdAt, Instant updatedAt, Long version) {
}
