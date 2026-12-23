package com.webmall.identity.domain;

import com.webmall.shared.audit.AuditableEntity;
import com.webmall.shared.domain.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.HashSet;
import java.util.Set;

/**
 * A named bundle of permissions. Global sets ({@code companyId} null, not custom) are seeded by migrations and managed
 * only by Webmall; custom sets belong to one company and are managed by its administrators. {@code audience} says who
 * a set may be assigned to, which keeps customer, owner and employee authority apart.
 */
@Entity
@Table(name = "permission_set")
@Getter
@Setter
@NoArgsConstructor
public class PermissionSet extends AuditableEntity {

    public enum Audience { CUSTOMER, COMPANY_OWNER, MERCHANT }

    public static final String STANDARD_CUSTOMER = "STANDARD_CUSTOMER";
    public static final String STANDARD_COMPANY_OWNER = "STANDARD_COMPANY_OWNER";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Null for the global sets. Plain id, like every tenant key. */
    @Column(name = "company_id", updatable = false)
    private Long companyId;

    @Column(nullable = false, length = 60)
    private String name;
    @Column(nullable = false, length = 120)
    private String label;
    @Column(length = 300)
    private String description;

    @Column(name = "is_custom", nullable = false, updatable = false)
    private boolean custom;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 15, updatable = false)
    private Audience audience = Audience.MERCHANT;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private RecordStatus status = RecordStatus.ACTIVE;

    @ManyToMany(fetch = FetchType.EAGER)
    @JoinTable(name = "permission_set_permission",
            joinColumns = @JoinColumn(name = "permission_set_id"),
            inverseJoinColumns = @JoinColumn(name = "permission_id"))
    private Set<PermissionDefinition> permissions = new HashSet<>();
}
