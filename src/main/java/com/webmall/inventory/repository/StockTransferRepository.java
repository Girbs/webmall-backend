package com.webmall.inventory.repository;

import com.webmall.inventory.domain.StockTransfer;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Every query is tenant-scoped: there is deliberately no finder that ignores companyId. */
public interface StockTransferRepository extends JpaRepository<StockTransfer, Long> {

    List<StockTransfer> findByCompanyIdOrderByDispatchedAtDescIdDesc(Long companyId);

    /** Transfers leaving or arriving at one of the given branches. */
    @Query("select t from StockTransfer t where t.companyId = :companyId and (t.sourceBranchId in :branchIds "
            + "or t.destinationBranchId in :branchIds) order by t.dispatchedAt desc, t.id desc")
    List<StockTransfer> findTouching(@Param("companyId") Long companyId, @Param("branchIds") Collection<Long> branchIds);

    Optional<StockTransfer> findByIdAndCompanyId(Long id, Long companyId);

    /** Serializes receive/cancel: a second request waits, then sees the status the first one left. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from StockTransfer t where t.id = :id and t.companyId = :companyId")
    Optional<StockTransfer> findForUpdate(@Param("id") Long id, @Param("companyId") Long companyId);
}
