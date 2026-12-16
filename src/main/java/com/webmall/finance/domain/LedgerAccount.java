package com.webmall.finance.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** One account of a merchant's chart of accounts. {@code systemKey} lets posting rules find it by role. */
@Entity
@Table(name = "ledger_account")
@Getter
@Setter
@NoArgsConstructor
public class LedgerAccount extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false, length = 10)
    private String code;

    @Column(nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private AccountClass classification;

    @Column(name = "system_key", length = 40, updatable = false)
    private String systemKey;

    @Column(nullable = false)
    private boolean active = true;

    public LedgerAccount(Long merchantId, String code, String name, AccountClass classification, String systemKey) {
        this.merchantId = merchantId;
        this.code = code;
        this.name = name;
        this.classification = classification;
        this.systemKey = systemKey;
    }
}
