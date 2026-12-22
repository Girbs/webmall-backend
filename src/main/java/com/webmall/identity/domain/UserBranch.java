package com.webmall.identity.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * A branch a {@link CompanyUser} is limited to. The company id is stored here only so the database can prove,
 * through composite foreign keys, that the membership and the branch belong to the same company.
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

    public UserBranch(Long companyId, Long branchId) {
        this.companyId = companyId;
        this.branchId = branchId;
    }
}
