package com.webmall.finance.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A way to group operating costs for the merchant ("Rent", "Utilities"). Each category is booked to its own expense
 * account of the chart, so the profit and loss statement shows one line per category.
 * (Not the same as the receiving module's landed-cost categories, which spread costs over received goods.)
 */
@Entity
@Table(name = "expense_category")
@Getter
@Setter
@NoArgsConstructor
public class ExpenseCategory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false, length = 80)
    private String name;

    @Column(name = "ledger_account_id", nullable = false, updatable = false)
    private Long ledgerAccountId;

    @Column(nullable = false)
    private boolean active = true;

    public ExpenseCategory(Long merchantId, String name, Long ledgerAccountId) {
        this.merchantId = merchantId;
        this.name = name;
        this.ledgerAccountId = ledgerAccountId;
    }
}
