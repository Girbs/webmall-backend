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
 * What one branch held, lot by lot, at the moment a count started. It never changes afterwards: the count compares
 * the shelves with it, and the adjustment points back at its lines.
 */
@Entity
@Table(name = "inventory_snapshot")
@Getter
@Setter
@NoArgsConstructor
public class InventorySnapshot extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "branch_id", nullable = false, updatable = false)
    private Long branchId;

    @Column(name = "taken_at", nullable = false, updatable = false)
    private Instant takenAt;

    @OneToMany(mappedBy = "snapshot", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<InventorySnapshotLine> lines = new ArrayList<>();

    public void addLine(InventorySnapshotLine line) {
        line.setSnapshot(this);
        lines.add(line);
    }
}
