package com.webmall.identity.domain;

import com.webmall.shared.audit.AuditableEntity;
import com.webmall.shared.domain.RecordStatus;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A person's membership of one company. It carries the activation {@code token} (a TEMPORARY, never-exposed
 * credential of the Salesforce onboarding contract), the status, and, for the company owner only, the global
 * Standard Company Owner {@link PermissionSet}. Employees get their authority per branch through {@link UserBranch}.
 */
@Entity
@Table(name = "company_user")
@Getter
@Setter
@NoArgsConstructor
public class CompanyUser extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User user;

    /** Tenant key. Plain id (not a JPA relation) so the identity module does not depend on company internals. */
    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    /** Only set for the company owner: the global Standard Company Owner set, which spans every branch. */
    @ManyToOne(fetch = FetchType.EAGER)
    @JoinColumn(name = "permission_set_id")
    private PermissionSet permissionSet;

    /**
     * TEMPORARY permanent access link token (random UUID v4), never exposed by any view or log. Experimentation
     * phase only; it is replaced by real authentication later. Uniqueness is enforced by the database
     * (uq_company_user_token). {@code @Getter} is the only accessor: no DTO maps this field.
     */
    @Column(length = 36)
    private String token;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private RecordStatus status = RecordStatus.ACTIVE;

    @Setter(AccessLevel.NONE)
    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "company_user_id", nullable = false, updatable = false)
    private Set<UserBranch> branches = new HashSet<>();

    public boolean isActive() {
        return status == RecordStatus.ACTIVE;
    }

    public boolean isOwner() {
        return permissionSet != null && permissionSet.getAudience() == PermissionSet.Audience.COMPANY_OWNER;
    }

    /** Makes the assignments exactly {@code assignments} (branch id -> role): adds, re-roles and removes. */
    public void assignBranches(java.util.Map<Long, Role> assignments) {
        branches.removeIf(b -> !assignments.containsKey(b.getBranchId()));
        for (UserBranch existing : branches) {
            existing.setRole(assignments.get(existing.getBranchId()));
        }
        Set<Long> present = branches.stream().map(UserBranch::getBranchId).collect(Collectors.toSet());
        assignments.forEach((branchId, role) -> {
            if (!present.contains(branchId)) {
                branches.add(new UserBranch(companyId, branchId, role));
            }
        });
    }

    /**
     * Optimistic-lock token of the whole team member (this membership plus the person). Both versions only ever
     * grow, so the sum changes whenever either row changes, including a name-only edit.
     */
    public long revision() {
        long personVersion = user.getVersion() == null ? 0 : user.getVersion();
        long membershipVersion = getVersion() == null ? 0 : getVersion();
        return personVersion + membershipVersion;
    }
}
