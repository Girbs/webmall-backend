package com.webmall.branch.domain;

import com.webmall.shared.audit.AuditableEntity;
import com.webmall.shared.domain.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/** An operational establishment (headquarters, warehouse, store, ...) that belongs to exactly one company. */
@Entity
@Table(name = "branch")
@Getter
@Setter
@NoArgsConstructor
public class Branch extends AuditableEntity {

    
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Tenant key. Plain id (not a JPA relation) so the branch module does not depend on company internals. */
    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(nullable = false, length = 30)
    private String code;
    @Column(nullable = false, length = 150)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "branch_type", nullable = false, length = 25)
    private BranchType type;

    @Column(name = "is_default", nullable = false)
    private boolean defaultBranch;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private RecordStatus status = RecordStatus.ACTIVE;

    @Column(length = 254)
    private String email;
    @Column(length = 40)
    private String phone;
    @Column(name = "address_line1", length = 200)
    private String addressLine1;
    @Column(name = "address_line2", length = 200)
    private String addressLine2;
    @Column(length = 100)
    private String city;
    @Column(length = 100)
    private String region;
    @Column(name = "postal_code", length = 20)
    private String postalCode;
    @Column(length = 2)
    private String country;
    @Column(length = 1000)
    private String notes;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "branch_operating_hours", joinColumns = @JoinColumn(name = "branch_id"))
    @OrderBy("dayOfWeek ASC")
    private List<OperatingHours> operatingHours = new ArrayList<>();

    public boolean isActive() {
        return status == RecordStatus.ACTIVE;
    }
}
