package com.webmall.identity.repository;

import com.webmall.identity.domain.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** Every finder is tenant-scoped: there is deliberately no way to load a role without its company. */
public interface RoleRepository extends JpaRepository<Role, Long> {

    List<Role> findByCompanyIdOrderByNameAsc(Long companyId);

    Optional<Role> findByIdAndCompanyId(Long id, Long companyId);

    boolean existsByCompanyIdAndNameIgnoreCase(Long companyId, String name);

    boolean existsByCompanyIdAndNameIgnoreCaseAndIdNot(Long companyId, String name, Long id);

    @Query("select count(ub) from UserBranch ub where ub.role.id = :roleId and ub.status = 'ACTIVE'")
    long countActiveAssignments(@Param("roleId") Long roleId);
}
