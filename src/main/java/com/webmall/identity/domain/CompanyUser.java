package com.webmall.identity.domain;

import com.webmall.shared.audit.AuditableEntity;
import com.webmall.shared.security.Role;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A person's membership of one company: it carries the {@link PermissionSet} that says what the person may do
 * there, the status, the branches the person is limited to, and the TEMPORARY activation token.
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

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "permission_set_id", nullable = false)
    private PermissionSet permissionSet;

    /**
     * TEMPORARY permanent access link token (random UUID v4), never exposed by any view or log.
     * Experimentation phase only; it is replaced by real authentication later. Uniqueness is enforced by the
     * database (uq_company_user_token).
     */
    @Column(length = 36)
    private String token;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private CompanyUserStatus status = CompanyUserStatus.ACTIVE;

    /** Branches a manager/staff member is limited to (an owner implicitly has all and stores none). */
    @Setter(AccessLevel.NONE)
    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    @JoinColumn(name = "company_user_id", nullable = false, updatable = false)
    private Set<UserBranch> branches = new HashSet<>();

    public boolean isActive() {
        return status == CompanyUserStatus.ACTIVE;
    }

    public void setActive(boolean active) {
        this.status = active ? CompanyUserStatus.ACTIVE : CompanyUserStatus.INACTIVE;
    }

    /** The portal role this membership's permission set stands for; empty for sets with no portal access. */
    public Optional<Role> portalRole() {
        return Role.fromPermissionSetCode(permissionSet.getCode());
    }

    public Set<Long> getBranchIds() {
        return branches.stream().map(UserBranch::getBranchId).collect(Collectors.toSet());
    }

    /** Makes the assigned branches exactly {@code branchIds}: adds the missing ones and drops the others. */
    public void assignBranches(Set<Long> branchIds) {
        branches.removeIf(b -> !branchIds.contains(b.getBranchId()));
        Set<Long> present = getBranchIds();
        for (Long branchId : branchIds) {
            if (!present.contains(branchId)) {
                branches.add(new UserBranch(companyId, branchId));
            }
        }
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
