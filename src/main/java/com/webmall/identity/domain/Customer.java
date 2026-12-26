package com.webmall.identity.domain;

import com.webmall.shared.audit.AuditableEntity;
import com.webmall.shared.domain.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * A shopper. One per person ({@link User}), and it belongs to no company: companies meet a customer only through the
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

    @OneToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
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

    public boolean isActive() {
        return status == RecordStatus.ACTIVE;
    }

    /** Optimistic-lock token of the whole customer (this profile plus the person): both versions only ever grow. */
    public long revision() {
        long personVersion = user.getVersion() == null ? 0 : user.getVersion();
        long profileVersion = getVersion() == null ? 0 : getVersion();
        return personVersion + profileVersion;
    }
}
