package com.webmall.branch.api;

import jakarta.validation.constraints.NotNull;

public record BranchStatusRequest(@NotNull Boolean active) {
}
