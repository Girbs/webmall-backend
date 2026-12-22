package com.webmall.branch.repository;

import com.webmall.branch.domain.Branch;
import com.webmall.branch.domain.BranchType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Every query is tenant-scoped: there is deliberately no finder that ignores companyId. */
public interface BranchRepository extends JpaRepository<Branch, Long> {

    List<Branch> findByCompanyIdOrderByTypeAscNameAsc(Long companyId);

    List<Branch> findByCompanyIdAndIdInOrderByTypeAscNameAsc(Long companyId, Collection<Long> ids);

    Optional<Branch> findByIdAndCompanyId(Long id, Long companyId);

    boolean existsByCompanyIdAndCodeIgnoreCase(Long companyId, String code);

    boolean existsByCompanyIdAndCodeIgnoreCaseAndIdNot(Long companyId, String code, Long id);

    long countByCompanyIdAndTypeAndActiveTrue(Long companyId, BranchType type);

    long countByParentId(Long parentId);
}
