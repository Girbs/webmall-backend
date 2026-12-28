package com.webmall.catalog.api;

import com.webmall.catalog.domain.UnitOfMeasure;
import com.webmall.shared.domain.RecordStatus;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;

/** Request and read models of the catalog module. {@code version} is required on update (optimistic locking). */
public final class CatalogDtos {

    private CatalogDtos() {
    }

    public record ProductRequest(
            @NotBlank @Size(max = 60) @Pattern(regexp = "[A-Za-z0-9._-]+", message = "letters, digits, . - and _ only") String sku,
            @NotBlank @Size(max = 200) String name,
            @Size(max = 2000) String description,
            @Size(max = 100) String brand,
            @Size(max = 60) String barcode,
            Long categoryId,
            UnitOfMeasure unit,
            @DecimalMin(value = "0", message = "must not be negative") BigDecimal salePrice,
            Boolean online, Boolean inStore,
            @Size(max = 1024) @Pattern(regexp = "https://[a-zA-Z0-9.-]+/[^\\s]*") String imageUrl,
            RecordStatus status,
            @Pattern(regexp="PHYSICAL|SERVICE|DIGITAL") String productType,
            @Pattern(regexp="UNIT|FIXED|HOURLY|DAILY|QUOTE") String pricingModel,
            Boolean bookingRequired, @jakarta.validation.constraints.Positive Integer durationMinutes,
            @Size(max=160) String serviceLocation, Long version) {
    }

    public record ProductView(Long id, String sku, String name, String description, String brand, String barcode, Long categoryId,
                              UnitOfMeasure unit, BigDecimal salePrice, boolean online, boolean inStore, String imageUrl,
                              RecordStatus status, Instant updatedAt,
                              Long version, String tracking, boolean varied, String productType, String pricingModel, boolean bookingRequired, Integer durationMinutes, String serviceLocation) {
    }

    public record SupplierRequest(
            @NotBlank @Size(max = 150) String name,
            @Size(max = 120) String contactName,
            @Email @Size(max = 254) String email,
            @Size(max = 40) String phone,
            @Size(max = 200) String addressLine1,
            @Size(max = 100) String city,
            @Size(max = 100) String region,
            @Pattern(regexp = "[A-Z]{2}", message = "must be an ISO 3166 alpha-2 code") String country,
            @Size(max = 60) String taxId,
            @Size(max = 1000) String notes,
            RecordStatus status,
            Long version) {
    }

    public record SupplierView(Long id, String name, String contactName, String email, String phone,
                               String addressLine1, String city, String region, String country, String taxId,
                               String notes, RecordStatus status, Instant updatedAt, Long version) {
    }

    public record CategoryView(Long id, Long parentId, String name, String slug, int sortOrder) {
    }
}
