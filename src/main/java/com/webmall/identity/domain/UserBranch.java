package com.webmall.identity.domain;

import com.webmall.shared.audit.AuditableEntity;
import com.webmall.shared.domain.RecordStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * One employee's assignment to one branch with one {@link Role}: the only place where branch-level authority is
 * granted. The company id is stored here so the database can prove, through composite foreign keys, that the
 * membership, the branch and the role belong to the same company.
 */
@Entity
@Table(name = "user_branch")
@Getter
@NoArgsConstructor
public class UserBranch extends AuditableEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;

    @Column(name = "branch_id", nullable = false, updatable = false)
    private Long branchId;

    @Setter
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "role_id", nullable = false)
    private Role role;

    @Setter
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private RecordStatus status = RecordStatus.ACTIVE;

    public UserBranch(Long companyId, Long branchId, Role role) {
        this.companyId = companyId;
        this.branchId = branchId;
        this.role = role;
    }

    public boolean isActive() {
        return status == RecordStatus.ACTIVE;
    }
}
