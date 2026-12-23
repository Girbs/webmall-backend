package com.webmall.inventory.repository;

import com.webmall.inventory.domain.Reception;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Every query is tenant-scoped: there is deliberately no finder that ignores companyId. */
public interface ReceptionRepository extends JpaRepository<Reception, Long> {

    List<Reception> findByCompanyIdOrderByReceivedAtDescIdDesc(Long companyId);

    List<Reception> findByCompanyIdAndBranchIdInOrderByReceivedAtDescIdDesc(Long companyId, Collection<Long> branchIds);

    Optional<Reception> findByIdAndCompanyId(Long id, Long companyId);

    /** Row lock for the post/cancel transitions: two concurrent requests are serialized, the second sees the new status. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reception r where r.id = :id and r.companyId = :companyId")
    Optional<Reception> findForUpdate(@Param("id") Long id, @Param("companyId") Long companyId);
}
