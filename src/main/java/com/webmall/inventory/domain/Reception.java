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
 * Goods entering one branch. A reception holds lines; once POSTED each line is a stock lot (see
 * {@link ReceptionLine}). Receptions are also how a transfer arrives and how an inventory surplus is recorded, so
 * stock only ever enters a branch through a reception line.
 */
@Entity
@Table(name = "reception")
@Getter
@Setter
@NoArgsConstructor
public class Reception extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "branch_id", nullable = false, updatable = false)
    private Long branchId;

    @Column(nullable = false, length = 30, updatable = false)
    private String reference;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 15, updatable = false)
    private ReceptionSource sourceType = ReceptionSource.PURCHASE;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ReceptionStatus status = ReceptionStatus.DRAFT;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(length = 1000)
    private String notes;

    @OneToMany(mappedBy = "reception", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<ReceptionLine> lines = new ArrayList<>();

    public void addLine(ReceptionLine line) {
        line.setReception(this);
        lines.add(line);
    }

    public boolean isDraft() {
        return status == ReceptionStatus.DRAFT;
    }
}
