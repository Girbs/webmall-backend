package com.webmall.catalog.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Asks the platform to add a category that is missing from the global tree. */
public record CategorySuggestionRequest(
        @NotBlank @Size(max = 120) String name,
        Long parentId,
        @Size(max = 500) String note) {
}
