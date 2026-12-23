package com.webmall.inventory.repository;

import com.webmall.inventory.domain.StockCount;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Every query is tenant-scoped: there is deliberately no finder that ignores companyId. */
public interface StockCountRepository extends JpaRepository<StockCount, Long> {

    List<StockCount> findByCompanyIdOrderByIdDesc(Long companyId);

    List<StockCount> findByCompanyIdAndBranchIdInOrderByIdDesc(Long companyId, Collection<Long> branchIds);

    Optional<StockCount> findByIdAndCompanyId(Long id, Long companyId);

    boolean existsByCompanyIdAndBranchIdAndStatus(Long companyId, Long branchId,
                                                  com.webmall.inventory.domain.CountStatus status);

    /** Serializes record / balance / cancel on one count: a second request waits and then sees the new status. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from StockCount c where c.id = :id and c.companyId = :companyId")
    Optional<StockCount> findForUpdate(@Param("id") Long id, @Param("companyId") Long companyId);
}
