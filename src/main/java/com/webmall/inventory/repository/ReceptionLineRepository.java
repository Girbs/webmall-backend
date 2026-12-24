package com.webmall.inventory.repository;

import com.webmall.inventory.domain.ReceptionLine;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ReceptionLineRepository extends JpaRepository<ReceptionLine, Long> {

    /**
     * The POSTED lots of one product in one branch, row-locked in a fixed order (by id, so two requests can never wait
     * on each other). Only the lot rows are locked: the reception status is tested by a sub-query, not a join. The
     * caller sorts FIFO and re-checks the status after the lock (see StockLedger.lockAndBalance). Always lock products
     * in ascending id order.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from ReceptionLine l where l.companyId = :companyId and l.branchId = :branchId "
            + "and l.productId = :productId and exists (select 1 from Reception r where r.id = l.reception.id "
            + "and r.status = com.webmall.inventory.domain.ReceptionStatus.POSTED) order by l.id asc")
    List<ReceptionLine> lockLots(@Param("companyId") Long companyId, @Param("branchId") Long branchId,
                                 @Param("productId") Long productId);

    @Query("select l from ReceptionLine l where l.id = :id and l.companyId = :companyId")
    Optional<ReceptionLine> findByIdAndCompanyId(@Param("id") Long id, @Param("companyId") Long companyId);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = "reception")
    List<ReceptionLine> findByCompanyIdAndIdIn(Long companyId, java.util.Collection<Long> ids);

    /** Every POSTED lot of the company, oldest first. */
    @Query("select l from ReceptionLine l join fetch l.reception r where l.companyId = :companyId "
            + "and r.status = com.webmall.inventory.domain.ReceptionStatus.POSTED order by r.receivedAt asc, l.id asc")
    List<ReceptionLine> findPostedLots(@Param("companyId") Long companyId);

    /** POSTED lots of the given branches only, oldest first. */
    @Query("select l from ReceptionLine l join fetch l.reception r where l.companyId = :companyId "
            + "and l.branchId in :branchIds and r.status = com.webmall.inventory.domain.ReceptionStatus.POSTED "
            + "order by r.receivedAt asc, l.id asc")
    List<ReceptionLine> findPostedLotsInBranches(@Param("companyId") Long companyId,
                                                 @Param("branchIds") java.util.Collection<Long> branchIds);
}
