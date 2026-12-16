package com.webmall.finance.repository;

import com.webmall.finance.domain.JournalEntry;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Tenant-scoped. Reports aggregate in the database: nothing loads whole ledgers into memory. */
public interface JournalEntryRepository extends JpaRepository<JournalEntry, Long> {

    Optional<JournalEntry> findByIdAndMerchantId(Long id, Long merchantId);

    Optional<JournalEntry> findByMerchantIdAndSourceKey(Long merchantId, String sourceKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from JournalEntry e where e.id = :id and e.merchantId = :merchantId")
    Optional<JournalEntry> findForUpdate(@Param("id") Long id, @Param("merchantId") Long merchantId);

    @Query("select e from JournalEntry e where e.merchantId = :merchantId "
            + "and (:from is null or e.entryDate >= :from) and (:to is null or e.entryDate <= :to) "
            + "and (:sourceType is null or e.sourceType = :sourceType) "
            + "and (lower(e.reference) like :pattern or lower(e.description) like :pattern) "
            + "order by e.entryDate desc, e.id desc")
    Page<JournalEntry> search(@Param("merchantId") Long merchantId, @Param("from") LocalDate from,
                              @Param("to") LocalDate to, @Param("sourceType") String sourceType,
                              @Param("pattern") String pattern, Pageable pageable);

    /** [ledgerAccountId, debit, credit] over a date range (null = unbounded), every posted entry counted. */
    @Query("select l.ledgerAccountId, coalesce(sum(l.debit), 0), coalesce(sum(l.credit), 0) "
            + "from JournalLine l join l.entry e where e.merchantId = :merchantId "
            + "and (:from is null or e.entryDate >= :from) and (:to is null or e.entryDate <= :to) "
            + "and (:locationId is null or l.locationId = :locationId) "
            + "group by l.ledgerAccountId")
    List<Object[]> totalsByAccount(@Param("merchantId") Long merchantId, @Param("from") LocalDate from,
                                   @Param("to") LocalDate to, @Param("locationId") Long locationId);

    /** [debit, credit] of one account up to (and including) a date; used for opening balances. */
    @Query("select coalesce(sum(l.debit), 0), coalesce(sum(l.credit), 0) from JournalLine l join l.entry e "
            + "where e.merchantId = :merchantId and l.ledgerAccountId = :accountId and e.entryDate < :before")
    List<Object[]> totalsBefore(@Param("merchantId") Long merchantId, @Param("accountId") Long accountId,
                                @Param("before") LocalDate before);

    /** Lines of one account in a date range, oldest first (the general ledger). */
    @Query("select e.entryDate, e.reference, e.description, l.debit, l.credit, e.id from JournalLine l "
            + "join l.entry e where e.merchantId = :merchantId and l.ledgerAccountId = :accountId "
            + "and (:from is null or e.entryDate >= :from) and (:to is null or e.entryDate <= :to) "
            + "order by e.entryDate asc, e.id asc, l.position asc")
    List<Object[]> ledgerLines(@Param("merchantId") Long merchantId, @Param("accountId") Long accountId,
                               @Param("from") LocalDate from, @Param("to") LocalDate to);

    /** Debits minus credits of one account up to (and including) a date; null = everything posted so far. */
    @Query("select coalesce(sum(l.debit), 0) - coalesce(sum(l.credit), 0) from JournalLine l join l.entry e "
            + "where e.merchantId = :merchantId and l.ledgerAccountId = :accountId "
            + "and (:upTo is null or e.entryDate <= :upTo)")
    BigDecimal netDebit(@Param("merchantId") Long merchantId, @Param("accountId") Long accountId,
                        @Param("upTo") LocalDate upTo);

    @Query("select coalesce(sum(l.debit), 0) - coalesce(sum(l.credit), 0) from JournalLine l join l.entry e "
            + "where e.merchantId = :merchantId")
    BigDecimal unbalancedAmount(@Param("merchantId") Long merchantId);
}
