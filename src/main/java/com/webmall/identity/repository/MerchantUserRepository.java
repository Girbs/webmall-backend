package com.webmall.identity.repository;

import com.webmall.identity.domain.MerchantUser;
import com.webmall.shared.security.Role;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** Tenant-scoped finders only, except the email lookup used to resolve the (mock/real) authenticated user. */
public interface MerchantUserRepository extends JpaRepository<MerchantUser, Long> {

    List<MerchantUser> findByMerchantIdOrderByFullNameAsc(Long merchantId);

    Optional<MerchantUser> findByIdAndMerchantId(Long id, Long merchantId);

    Optional<MerchantUser> findByEmailIgnoreCase(String email);

    boolean existsByEmailIgnoreCase(String email);

    Optional<MerchantUser> findByAccessToken(String accessToken);

    /** The oldest active user of the given role: the owner created at registration. */
    Optional<MerchantUser> findFirstByMerchantIdAndRoleOrderByIdAsc(Long merchantId, Role role);

    long countByMerchantIdAndRoleAndActiveTrue(Long merchantId, Role role);
}
