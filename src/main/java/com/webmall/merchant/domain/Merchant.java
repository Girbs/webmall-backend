package com.webmall.merchant.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

/**
 * A seller on WebMall: an individual or a registered enterprise. It is the tenant boundary - every
 * merchant-owned row in the other modules carries this id.
 */
@Entity
@Table(name = "merchant")
@Getter
@Setter
@NoArgsConstructor
public class Merchant extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Identification
    @Column(nullable = false, length = 200)
    private String legalName;
    @Column(nullable = false, length = 150)
    private String displayName;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MerchantType merchantType;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private BusinessCategory businessCategory;
    @Column(length = 60)
    private String registrationNumber;
    @Column(length = 60)
    private String taxId;

    // Contact
    @Column(nullable = false, length = 254)
    private String email;
    @Column(length = 40)
    private String phone;
    @Column(length = 255)
    private String website;

    // Operational settings
    @Column(nullable = false, length = 2)
    private String country;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false, length = 60)
    private String timezone;
    @Column(nullable = false)
    private boolean pricesIncludeTax;
    @Column(nullable = false, precision = 7, scale = 4)
    private BigDecimal defaultTaxRate = BigDecimal.ZERO;

    // Sales channels
    @Column(nullable = false)
    private boolean sellsOnline;
    @Column(nullable = false)
    private boolean sellsInStore;
    @Column(nullable = false)
    private boolean offersServices;

    // Branding & storefront
    @Column(length = 80)
    private String storefrontSlug;
    @Column(nullable = false)
    private boolean storefrontPublished;
    @Column(length = 200)
    private String tagline;
    @Column(length = 2000)
    private String description;
    @Column(length = 500)
    private String logoUrl;
    @Column(length = 7)
    private String brandColor;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private MerchantStatus status = MerchantStatus.ACTIVE;
}
