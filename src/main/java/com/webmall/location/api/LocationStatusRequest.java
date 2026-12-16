package com.webmall.location.api;

import jakarta.validation.constraints.NotNull;

public record LocationStatusRequest(@NotNull Boolean active) {
}
