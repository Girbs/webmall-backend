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

    /**
     * How many active team memberships of the company the customer holds: through the customer's own account, or
     * (for a guest who has no account yet) through a contact address that is a team member's sign-in address. A
     * membership that carries only the customer permission set gives no authority and does not count.
     */
    @Query(value = """
            select count(*) from company_user m join app_user u on u.id = m.user_id
            left join permission_set ps on ps.id = m.permission_set_id
            join customer c on c.id = :customer
            where m.company_id = :company and m.status = 'ACTIVE' and (ps.id is null or ps.audience <> 'CUSTOMER')
            and (m.user_id = c.user_id or lower(u.email) = lower(c.contact_email))""", nativeQuery = true)
    long teamMemberships(@Param("customer") Long customer, @Param("company") Long company);

    /** The same count for a buyer known only by e-mail address, such as a guest who is still getting a quote. */
    @Query(value = """
            select count(*) from company_user m join app_user u on u.id = m.user_id
            left join permission_set ps on ps.id = m.permission_set_id
            where m.company_id = :company and m.status = 'ACTIVE' and (ps.id is null or ps.audience <> 'CUSTOMER')
            and lower(u.email) = lower(:email)""", nativeQuery = true)
    long teamMembershipsByEmail(@Param("email") String email, @Param("company") Long company);
}
