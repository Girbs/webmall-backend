package com.webmall.branch.repository;

import com.webmall.branch.domain.Branch;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Every query is tenant-scoped: there is deliberately no finder that ignores companyId. */
public interface BranchRepository extends JpaRepository<Branch, Long> {

    List<Branch> findByCompanyIdOrderByTypeAscNameAsc(Long companyId);

    List<Branch> findByCompanyIdAndIdInOrderByTypeAscNameAsc(Long companyId, Collection<Long> ids);

    Optional<Branch> findByIdAndCompanyId(Long id, Long companyId);

    boolean existsByCompanyIdAndCodeIgnoreCase(Long companyId, String code);

    /**
     * Exclusive row lock on the branch: held by a stock count while it takes its snapshot, so no stock movement can
     * slip in between. Loaded by HQL (not by id), so the eager operating hours are read by a second select and the
     * lock is applied to the branch row only.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from Branch b where b.id = :id and b.companyId = :companyId")
    Optional<Branch> findForUpdate(@Param("id") Long id, @Param("companyId") Long companyId);

    /** Shared row lock: every stock movement holds it, so movements run together but never alongside a count start. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("select b from Branch b where b.id = :id and b.companyId = :companyId")
    Optional<Branch> findForShare(@Param("id") Long id, @Param("companyId") Long companyId);

    /** Active branches, headquarters (the default branch) first, then by id: the order orders are offered to them. */
    @Query("select b.id from Branch b where b.companyId = :companyId "
            + "and b.status = com.webmall.shared.domain.RecordStatus.ACTIVE order by b.defaultBranch desc, b.id asc")
    List<Long> findActiveIdsDefaultFirst(@Param("companyId") Long companyId);
}
