package com.webmall.inventory.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * One quantity of one product taken from one source lot ({@code sourceStockId}) and, once the transfer is received,
 * the lot it became at the destination ({@code destinationStockId}). Both are reception lines; composite foreign keys
 * guarantee they are lots of this company, of the right branch and of the same product.
 */
@Entity
@Table(name = "stock_transfer_line")
@Getter
@Setter
@NoArgsConstructor
public class StockTransferLine extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "transfer_id", nullable = false, updatable = false)
    private StockTransfer transfer;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;
    @Column(name = "source_branch_id", nullable = false, updatable = false)
    private Long sourceBranchId;
    @Column(name = "destination_branch_id", nullable = false, updatable = false)
    private Long destinationBranchId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private Long productId;

    @Column(name = "source_stock_id", nullable = false, updatable = false)
    private Long sourceStockId;

    @Column(name = "destination_stock_id")
    private Long destinationStockId;

    @Column(nullable = false, precision = 19, scale = 4, updatable = false)
    private BigDecimal quantity;
}
