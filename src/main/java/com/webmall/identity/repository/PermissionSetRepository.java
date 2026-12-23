package com.webmall.identity.repository;

import com.webmall.identity.domain.PermissionSet;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface PermissionSetRepository extends JpaRepository<PermissionSet, Long> {

    /** A global set, by its seeded name. */
    Optional<PermissionSet> findByNameAndCustomFalse(String name);

    /** Global sets plus the company's own custom sets - never another company's. */
    List<PermissionSet> findByCompanyIdIsNullOrCompanyIdOrderByCustomAscLabelAsc(Long companyId);

    Optional<PermissionSet> findByIdAndCompanyId(Long id, Long companyId);

    boolean existsByCompanyIdAndNameIgnoreCase(Long companyId, String name);

    boolean existsByCompanyIdAndNameIgnoreCaseAndIdNot(Long companyId, String name, Long id);
}
