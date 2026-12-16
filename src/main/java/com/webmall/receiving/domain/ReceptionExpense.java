package com.webmall.receiving.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/** An extra cost of bringing the goods in (transport, customs ...), spread over the lines of the reception. */
@Entity
@Table(name = "reception_expense")
@Getter
@Setter
@NoArgsConstructor
public class ReceptionExpense {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reception_id", nullable = false, updatable = false)
    private Reception reception;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false)
    private int position;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 25)
    private ExpenseCategory category;

    @Column(length = 200)
    private String description;

    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(name = "allocation_method", nullable = false, length = 10)
    private AllocationMethod allocationMethod = AllocationMethod.VALUE;

    public ReceptionExpense(Long merchantId, ExpenseCategory category, String description, BigDecimal amount,
                            AllocationMethod allocationMethod) {
        this.merchantId = merchantId;
        this.category = category;
        this.description = description;
        this.amount = amount;
        this.allocationMethod = allocationMethod;
    }
}
