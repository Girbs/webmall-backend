package com.webmall.identity.repository;

import com.webmall.identity.domain.Customer;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

    Optional<Customer> findByGuestKey(String hash);
    Optional<Customer> findByTrackingHash(String hash);
    Optional<Customer> findByVerificationHash(String hash);

    Optional<Customer> findByUserEmailIgnoreCase(String email);

    /**
     * Serializes the changes one customer makes to their own addresses, so two requests can never leave two default
     * addresses behind (a partial unique index would do it but is not portable).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Customer c where c.id = :id")
    Optional<Customer> findForUpdate(@Param("id") Long id);
}
