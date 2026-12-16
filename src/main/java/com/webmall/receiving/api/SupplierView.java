package com.webmall.receiving.api;

import java.time.Instant;

public record SupplierView(Long id, String name, String contactName, String email, String phone, String address,
                           String taxId, String paymentTerms, String notes, boolean active, Instant createdAt,
                           Instant updatedAt, Long version) {
}
