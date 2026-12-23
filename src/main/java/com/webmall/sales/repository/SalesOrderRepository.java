package com.webmall.sales.repository;

import com.webmall.sales.domain.SalesOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Orders are reached either through their company (the merchant side) or through their customer (the shopper side):
 * there is deliberately no finder by id alone.
 */
public interface SalesOrderRepository extends JpaRepository<SalesOrder, Long> {

    List<SalesOrder> findByCompanyIdOrderByIdDesc(Long companyId);

    List<SalesOrder> findByCompanyIdAndBranchIdInOrderByIdDesc(Long companyId, Collection<Long> branchIds);

    List<SalesOrder> findByCustomerIdOrderByIdDesc(Long customerId);

    Optional<SalesOrder> findByIdAndCompanyId(Long id, Long companyId);

    Optional<SalesOrder> findByIdAndCustomerId(Long id, Long customerId);

    Optional<SalesOrder> findByCustomerIdAndClientReference(Long customerId, String clientReference);

    /** Serializes cancel (and later shipping) on one order: a second request waits and then sees the new status. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from SalesOrder o where o.id = :id and o.companyId = :companyId")
    Optional<SalesOrder> findForUpdateOfCompany(@Param("id") Long id, @Param("companyId") Long companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from SalesOrder o where o.id = :id and o.customerId = :customerId")
    Optional<SalesOrder> findForUpdateOfCustomer(@Param("id") Long id, @Param("customerId") Long customerId);
}
