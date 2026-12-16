package com.webmall.catalog.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Registers an image by URL. Only https URLs are accepted (checked in the service). */
public record ImageRequest(
        @NotBlank @Size(max = 500) String url,
        @Size(max = 200) String altText,
        Long variantId) {
}
