package com.webmall.identity.repository;

import com.webmall.identity.domain.CompanyUser;
import com.webmall.identity.domain.CompanyUserStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** Tenant-scoped finders only, except the email and token lookups used to resolve the signed-in membership. */
public interface CompanyUserRepository extends JpaRepository<CompanyUser, Long> {

    List<CompanyUser> findByCompanyIdOrderByUserFullNameAsc(Long companyId);

    /** The membership of a person (app_user id) in one company. */
    Optional<CompanyUser> findByUserIdAndCompanyId(Long userId, Long companyId);

    List<CompanyUser> findByUserEmailIgnoreCaseOrderByIdAsc(String email);

    Optional<CompanyUser> findByToken(String token);

    long countByCompanyIdAndPermissionSetCodeAndStatus(Long companyId, String permissionSetCode,
                                                       CompanyUserStatus status);
}
