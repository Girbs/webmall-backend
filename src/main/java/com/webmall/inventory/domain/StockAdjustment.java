package com.webmall.inventory.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * "Balance Stock": the corrections that make the books match a finished count. There is at most one adjustment per
 * count (a database unique key), which is what makes balancing idempotent: a count can be balanced once, ever.
 */
@Entity
@Table(name = "stock_adjustment")
@Getter
@Setter
@NoArgsConstructor
public class StockAdjustment extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "branch_id", nullable = false, updatable = false)
    private Long branchId;

    @Column(name = "stock_count_id", nullable = false, updatable = false)
    private Long stockCountId;

    @Column(nullable = false, length = 30, updatable = false)
    private String reference;

    @Column(name = "adjusted_at", nullable = false, updatable = false)
    private Instant adjustedAt;

    @OneToMany(mappedBy = "adjustment", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<StockAdjustmentItem> items = new ArrayList<>();

    public void addItem(StockAdjustmentItem item) {
        item.setAdjustment(this);
        items.add(item);
    }
}
