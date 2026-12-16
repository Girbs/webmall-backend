package com.webmall.location.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/** A branch, store or warehouse that belongs to exactly one merchant. */
@Entity
@Table(name = "location")
@Getter
@Setter
@NoArgsConstructor
public class Location extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Tenant key. Plain id (not a JPA relation) so the location module does not depend on merchant internals. */
    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    /** Optional parent BRANCH for a store or warehouse. */
    @Column(name = "parent_id")
    private Long parentId;

    @Column(nullable = false, length = 30)
    private String code;
    @Column(nullable = false, length = 150)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "location_type", nullable = false, length = 15)
    private LocationType type;

    @Column(name = "is_default", nullable = false)
    private boolean defaultLocation;
    @Column(nullable = false)
    private boolean active = true;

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
    @CollectionTable(name = "location_operating_hours", joinColumns = @JoinColumn(name = "location_id"))
    @OrderBy("dayOfWeek ASC")
    private List<OperatingHours> operatingHours = new ArrayList<>();
}
