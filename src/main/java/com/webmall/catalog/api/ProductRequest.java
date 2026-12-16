package com.webmall.catalog.api;

import com.webmall.catalog.domain.ProductStatus;
import com.webmall.catalog.domain.UnitOfMeasure;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Create/update payload for a product and all its variants (saved as one unit).
 * {@code version} is required on update (optimistic locking) and ignored on create.
 * {@code status} is the status to save: a product can only become ACTIVE when it passes the activation rules.
 */
public record ProductRequest(
        @NotBlank @Size(max = 200) String name,
        @Size(max = 4000) String description,
        @Size(max = 120) String brand,
        @NotNull Long categoryId,
        ProductStatus status,
        @Size(max = 40) String option1Name,
        @Size(max = 40) String option2Name,
        @Size(max = 40) String option3Name,
        UnitOfMeasure unitOfMeasure,
        @NotEmpty @Size(max = 100) @Valid List<VariantRequest> variants,
        Long version) {
}
