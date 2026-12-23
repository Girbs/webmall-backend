package com.webmall.branch.api;

import com.webmall.shared.domain.RecordStatus;
import jakarta.validation.constraints.NotNull;

public record BranchStatusRequest(@NotNull RecordStatus status) {
}
