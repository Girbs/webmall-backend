package com.webmall.receiving.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SupplierRequest(
        @NotBlank @Size(max = 150) String name,
        @Size(max = 120) String contactName,
        @Email @Size(max = 254) String email,
        @Size(max = 40) String phone,
        @Size(max = 300) String address,
        @Size(max = 60) String taxId,
        @Size(max = 120) String paymentTerms,
        @Size(max = 500) String notes,
        Boolean active,
        Long version) {
}
