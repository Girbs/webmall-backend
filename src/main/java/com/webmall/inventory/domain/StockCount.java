package com.webmall.inventory.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/** A physical count of one branch against the snapshot taken when it started. */
@Entity
@Table(name = "stock_count")
@Getter
@Setter
@NoArgsConstructor
public class StockCount extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "branch_id", nullable = false, updatable = false)
    private Long branchId;

    @OneToOne(cascade = CascadeType.ALL, fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "snapshot_id", nullable = false, updatable = false)
    private InventorySnapshot snapshot;

    @Column(nullable = false, length = 30, updatable = false)
    private String reference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private CountStatus status = CountStatus.OPEN;

    @Column(length = 1000)
    private String notes;

    @OneToMany(mappedBy = "stockCount", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<StockCountItem> items = new ArrayList<>();

    public void addItem(StockCountItem item) {
        item.setStockCount(this);
        items.add(item);
    }

    public boolean isOpen() {
        return status == CountStatus.OPEN;
    }
}
