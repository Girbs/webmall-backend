package com.webmall.receiving.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "supplier")
@Getter
@Setter
@NoArgsConstructor
public class Supplier extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false, length = 150)
    private String name;

    @Column(name = "contact_name", length = 120)
    private String contactName;

    @Column(length = 254)
    private String email;

    @Column(length = 40)
    private String phone;

    @Column(length = 300)
    private String address;

    @Column(name = "tax_id", length = 60)
    private String taxId;

    @Column(name = "payment_terms", length = 120)
    private String paymentTerms;

    @Column(length = 500)
    private String notes;

    @Column(nullable = false)
    private boolean active = true;

    public Supplier(Long merchantId) {
        this.merchantId = merchantId;
    }
}
