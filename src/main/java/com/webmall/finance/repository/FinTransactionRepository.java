package com.webmall.finance.repository;

import com.webmall.finance.domain.FinTransaction;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface FinTransactionRepository extends JpaRepository<FinTransaction, Long> {

    Optional<FinTransaction> findByIdAndMerchantId(Long id, Long merchantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from FinTransaction t where t.id = :id and t.merchantId = :merchantId")
    Optional<FinTransaction> findForUpdate(@Param("id") Long id, @Param("merchantId") Long merchantId);

    Optional<FinTransaction> findByMerchantIdAndIdempotencyKey(Long merchantId, String idempotencyKey);

    List<FinTransaction> findByMerchantIdAndTransferGroupOrderByIdAsc(Long merchantId, String transferGroup);

    /**
     * {@code restrict} limits the result to {@code accountIds} (managers see only the accounts of their locations);
     * the list must never be empty, pass a sentinel id when nothing is visible.
     */
    @Query("select t from FinTransaction t where t.merchantId = :merchantId "
            + "and (:accountId is null or t.accountId = :accountId) "
            + "and (:restrict = false or t.accountId in :accountIds) "
            + "and (:from is null or t.date >= :from) and (:to is null or t.date <= :to) "
            + "and (:kind is null or t.kind = :kind) "
            + "and (lower(t.reference) like :pattern or lower(coalesce(t.description, '')) like :pattern "
            + "or lower(coalesce(t.partyName, '')) like :pattern) "
            + "order by t.date desc, t.id desc")
    Page<FinTransaction> search(@Param("merchantId") Long merchantId, @Param("accountId") Long accountId,
                                @Param("restrict") boolean restrict,
                                @Param("accountIds") java.util.Collection<Long> accountIds,
                                @Param("from") LocalDate from, @Param("to") LocalDate to,
                                @Param("kind") FinTransaction.TxnKind kind, @Param("pattern") String pattern,
                                Pageable pageable);

    /** Newest first, for the "recent activity" lists. */
    List<FinTransaction> findTop10ByMerchantIdAndAccountIdOrderByDateDescIdDesc(Long merchantId, Long accountId);
}
