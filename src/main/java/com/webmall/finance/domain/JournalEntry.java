package com.webmall.finance.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * One business event written as balanced debits and credits. A posted entry is never edited or deleted: a mistake
 * is corrected by a reversing entry that points back at it. {@code sourceKey} is unique per merchant, so the same
 * business event can never be posted twice.
 */
@Entity
@Table(name = "journal_entry")
@Getter
@Setter
@NoArgsConstructor
public class JournalEntry extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false, updatable = false, length = 30)
    private String reference;

    @Column(name = "entry_date", nullable = false, updatable = false)
    private LocalDate entryDate;

    @Column(nullable = false, updatable = false, length = 300)
    private String description;

    @Column(name = "source_type", nullable = false, updatable = false, length = 30)
    private String sourceType;

    @Column(name = "source_id", updatable = false)
    private Long sourceId;

    @Column(name = "source_key", nullable = false, updatable = false, length = 120)
    private String sourceKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private EntryStatus status = EntryStatus.POSTED;

    @Column(name = "reverses_entry_id", updatable = false)
    private Long reversesEntryId;

    @Column(name = "reversed_by_entry_id")
    private Long reversedByEntryId;

    @Column(name = "reversal_reason", length = 300)
    private String reversalReason;

    @Column(name = "posted_at", nullable = false, updatable = false)
    private Instant postedAt = Instant.now();

    @Column(name = "posted_by", length = 120, updatable = false)
    private String postedBy;

    @OneToMany(mappedBy = "entry", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position asc")
    @BatchSize(size = 50)
    private List<JournalLine> lines = new ArrayList<>();

    public JournalEntry(Long merchantId, String reference, LocalDate entryDate, String description,
                        String sourceType, Long sourceId, String sourceKey, String postedBy) {
        this.merchantId = merchantId;
        this.reference = reference;
        this.entryDate = entryDate;
        this.description = description;
        this.sourceType = sourceType;
        this.sourceId = sourceId;
        this.sourceKey = sourceKey;
        this.postedBy = postedBy;
    }

    public void addLine(JournalLine line) {
        line.setEntry(this);
        line.setPosition(lines.size());
        lines.add(line);
    }

    public BigDecimal totalDebit() {
        return lines.stream().map(JournalLine::getDebit).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public BigDecimal totalCredit() {
        return lines.stream().map(JournalLine::getCredit).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
