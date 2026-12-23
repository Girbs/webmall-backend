package com.webmall.catalog.domain;

import com.webmall.shared.audit.AuditableEntity;
import com.webmall.shared.domain.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** A company that sells goods to this company. It is recorded on each reception line, so cost history stays per supplier. */
@Entity
@Table(name = "supplier")
@Getter
@Setter
@NoArgsConstructor
public class Supplier extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(nullable = false, length = 150)
    private String name;
    @Column(name = "contact_name", length = 120)
    private String contactName;
    @Column(length = 254)
    private String email;
    @Column(length = 40)
    private String phone;
    @Column(name = "address_line1", length = 200)
    private String addressLine1;
    @Column(length = 100)
    private String city;
    @Column(length = 100)
    private String region;
    @Column(length = 2)
    private String country;
    @Column(name = "tax_id", length = 60)
    private String taxId;
    @Column(length = 1000)
    private String notes;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private RecordStatus status = RecordStatus.ACTIVE;

    public boolean isActive() {
        return status == RecordStatus.ACTIVE;
    }
}
