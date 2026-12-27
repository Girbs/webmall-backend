package com.webmall.identity.domain;

import com.webmall.shared.audit.AuditableEntity;
import com.webmall.shared.domain.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A shopper. Optionally linked to a verified identity, and it belongs to no company: companies meet a customer only through the
 * orders that customer places with them. What the customer may do comes from a CUSTOMER permission set (the basic
 * one lets them purchase); the database refuses any other kind of set here.
 */
@Entity
@Table(name = "customer")
@Getter
@Setter
@NoArgsConstructor
public class Customer extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "permission_set_id", nullable = false)
    private PermissionSet permissionSet;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private RecordStatus status = RecordStatus.ACTIVE;

    private java.time.Instant verifiedAt;
    private java.time.Instant termsAcceptedAt;

    @com.fasterxml.jackson.annotation.JsonIgnore
    @Column(length = 64)
    private String verificationHash;
    private java.time.Instant verificationExpiresAt;

    @Column(length=20) private String activationPhone;
    @Column(length=254) private String contactEmail;
    @Column(length=150) private String contactName;
    @Column(length=32) private String acquisitionSource;
    private Long registeringUser;
    private Long registeringCompany;
    private Long registeringBranch;
    private Long referredBy;
    private java.time.Instant consentAt;
    @com.fasterxml.jackson.annotation.JsonIgnore @Column(length=64) private String guestKey;
    @com.fasterxml.jackson.annotation.JsonIgnore @Column(length=64) private String trackingHash;
    private java.time.Instant trackingUntil;

    public String getAccountStatus() {
        return verifiedAt != null ? "ACTIVE" : user != null || consentAt != null ? "PENDING_ACTIVATION" : "GUEST";
    }

    public boolean isActive() {
        return status == RecordStatus.ACTIVE;
    }

    /** Optimistic-lock token of the whole customer (this profile plus the person): both versions only ever grow. */
    public long revision() {
        long personVersion = user == null || user.getVersion() == null ? 0 : user.getVersion();
        long profileVersion = getVersion() == null ? 0 : getVersion();
        return personVersion + profileVersion;
    }
}
