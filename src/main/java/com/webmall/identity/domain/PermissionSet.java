package com.webmall.identity.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.util.HashSet;
import java.util.Set;

/**
 * A named bundle of permissions (STANDARD_CUSTOMER, STANDARD_COMPANY_OWNER, MERCHANT_MANAGER, ...). Seeded and
 * changed by migrations, read-only for the application: it decides what a {@link CompanyUser} may do.
 */
@Entity
@Immutable
@Table(name = "permission_set")
@Getter
@NoArgsConstructor
public class PermissionSet {

    @Id
    private Long id;

    @Column(nullable = false, length = 60)
    private String code;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(length = 300)
    private String description;

    @ManyToMany(fetch = FetchType.EAGER)
    @Immutable
    @JoinTable(name = "permission_set_permission",
            joinColumns = @JoinColumn(name = "permission_set_id"),
            inverseJoinColumns = @JoinColumn(name = "permission_id"))
    private Set<PermissionDefinition> permissions = new HashSet<>();
}
