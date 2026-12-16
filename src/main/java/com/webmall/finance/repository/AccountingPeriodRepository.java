package com.webmall.finance.repository;

import com.webmall.finance.domain.AccountingPeriod;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface AccountingPeriodRepository extends JpaRepository<AccountingPeriod, Long> {

    Optional<AccountingPeriod> findByIdAndMerchantId(Long id, Long merchantId);

    List<AccountingPeriod> findByMerchantIdOrderByStartDateDesc(Long merchantId);

    /** True when the date falls inside a closed period of the merchant. */
    @Query("select count(p) > 0 from AccountingPeriod p where p.merchantId = :merchantId "
            + "and p.status = com.webmall.finance.domain.AccountingPeriod$PeriodStatus.CLOSED "
            + "and :date between p.startDate and p.endDate")
    boolean isClosedOn(@Param("merchantId") Long merchantId, @Param("date") LocalDate date);

    @Query("select count(p) > 0 from AccountingPeriod p where p.merchantId = :merchantId "
            + "and p.startDate <= :end and p.endDate >= :start")
    boolean overlaps(@Param("merchantId") Long merchantId, @Param("start") LocalDate start,
                     @Param("end") LocalDate end);
}
