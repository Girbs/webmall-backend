package com.webmall.identity.domain;

import com.webmall.shared.audit.AuditableEntity;
import com.webmall.shared.security.Role;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.HashSet;
import java.util.Set;

/**
 * A person who works for a merchant. No password: real authentication is a later sprint, and the future
 * identity provider will map its subject to this record by email.
 */
@Entity
@Table(name = "identity_user")
@Getter
@Setter
@NoArgsConstructor
public class MerchantUser extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "merchant_id", nullable = false, updatable = false)
    private Long merchantId;

    @Column(nullable = false, length = 254)
    private String email;

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    @Column(nullable = false)
    private boolean active = true;

    /**
     * TEMPORARY permanent access link token (random UUID v4), never exposed by any view or log.
     * Experimentation phase only; it is replaced by real authentication later.
     */
    @Column(name = "access_token", length = 36, unique = true)
    private String accessToken;

    /** Locations a MANAGER/STAFF user is assigned to (owners implicitly have all). */
    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "identity_user_location", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "location_id", nullable = false)
    private Set<Long> locationIds = new HashSet<>();
}
