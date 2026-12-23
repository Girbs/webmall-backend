package com.webmall.identity.repository;

import com.webmall.identity.domain.CompanyUser;
import com.webmall.shared.domain.RecordStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** Tenant-scoped finders only, except the email and token lookups used to resolve the signed-in membership. */
public interface CompanyUserRepository extends JpaRepository<CompanyUser, Long> {

    List<CompanyUser> findByCompanyIdOrderByUserFirstNameAscUserLastNameAsc(Long companyId);

    /** The membership of a person (app_user id) in one company. */
    Optional<CompanyUser> findByUserIdAndCompanyId(Long userId, Long companyId);

    /** How many companies a person belongs to; a person shared by several companies is never edited by one of them. */
    long countByUserId(Long userId);

    List<CompanyUser> findByUserEmailIgnoreCaseOrderByIdAsc(String email);

    Optional<CompanyUser> findByToken(String token);

    long countByCompanyIdAndPermissionSetAudienceAndStatus(Long companyId,
                                                           com.webmall.identity.domain.PermissionSet.Audience audience,
                                                           RecordStatus status);
}
