package com.webmall.inventory.repository;

import com.webmall.inventory.domain.InventorySnapshot;
import com.webmall.inventory.domain.StockCount;
import org.springframework.data.jpa.repository.EntityGraph;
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

    @EntityGraph(attributePaths = {"snapshot", "items"})
    List<StockCount> findByCompanyIdOrderByIdDesc(Long companyId);

    @EntityGraph(attributePaths = {"snapshot", "items"})
    List<StockCount> findByCompanyIdAndBranchIdInOrderByIdDesc(Long companyId, Collection<Long> branchIds);

    // Fetch the second collection separately to avoid multiplying count items by snapshot lots.
    @Query("select s from InventorySnapshot s left join fetch s.lines where s.companyId = :company and s.id in :ids")
    List<InventorySnapshot> snapshotsWithLines(@Param("company") Long company, @Param("ids") Collection<Long> ids);

    Optional<StockCount> findByIdAndCompanyId(Long id, Long companyId);

    boolean existsByCompanyIdAndBranchIdAndStatus(Long companyId, Long branchId,
                                                  com.webmall.inventory.domain.CountStatus status);

    /** Serializes record / balance / cancel on one count: a second request waits and then sees the new status. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from StockCount c where c.id = :id and c.companyId = :companyId")
    Optional<StockCount> findForUpdate(@Param("id") Long id, @Param("companyId") Long companyId);
}
