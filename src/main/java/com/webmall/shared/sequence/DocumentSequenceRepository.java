package com.webmall.shared.sequence;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface DocumentSequenceRepository extends JpaRepository<DocumentSequence, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from DocumentSequence s where s.merchantId = :merchantId and s.docType = :docType "
            + "and s.seqYear = :year")
    Optional<DocumentSequence> findForUpdate(@Param("merchantId") Long merchantId, @Param("docType") String docType,
                                             @Param("year") int year);

    /** Creates the counter unless it exists, so the first two concurrent callers cannot both insert it. */
    @Modifying
    @Query(value = "insert into document_sequence (merchant_id, doc_type, seq_year, current_number) "
            + "values (:merchantId, :docType, :year, 0) on conflict do nothing", nativeQuery = true)
    int insertIfAbsent(@Param("merchantId") Long merchantId, @Param("docType") String docType,
                       @Param("year") int year);
}
