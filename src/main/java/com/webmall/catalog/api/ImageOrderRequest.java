package com.webmall.catalog.api;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

/** The full list of the product's image ids in the desired display order (the first one is the main image). */
public record ImageOrderRequest(@NotEmpty List<Long> imageIds) {
}
