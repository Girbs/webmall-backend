package com.webmall.catalog.api;

import jakarta.validation.constraints.NotNull;

/** Archive or restore (to draft) a product. */
public record ProductStatusRequest(@NotNull Boolean archived) {
}
