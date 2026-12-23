package com.webmall.inventory.api;

import com.webmall.inventory.domain.TransferStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** Request and read models of stock transfers between branches. */
public final class TransferDtos {

    private TransferDtos() {
    }

    public record TransferLineRequest(
            @NotNull Long productId,
            @NotNull @DecimalMin(value = "0.0001", message = "must be greater than zero") BigDecimal quantity) {
    }

    /** The lots are chosen by the system, oldest first; the caller only says which product and how much. */
    public record TransferRequest(
            @NotNull Long sourceBranchId,
            @NotNull Long destinationBranchId,
            @Size(max = 1000) String notes,
            @NotEmpty @Valid List<TransferLineRequest> lines) {
    }

    public record TransferLineView(Long id, Long productId, Long sourceStockId, Long destinationStockId,
                                   BigDecimal quantity) {
    }

    public record TransferView(Long id, String reference, Long sourceBranchId, Long destinationBranchId,
                               TransferStatus status, Instant dispatchedAt, Instant receivedAt, String notes,
                               List<TransferLineView> lines, Instant updatedAt, Long version) {
    }
}
