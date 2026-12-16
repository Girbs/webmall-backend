package com.webmall.receiving.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Why a reception was called off or closed short. Kept in the activity history. */
public record ReasonRequest(@NotBlank @Size(max = 300) String reason) {
}
