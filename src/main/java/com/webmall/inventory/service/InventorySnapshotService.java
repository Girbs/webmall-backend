package com.webmall.inventory.service;

import com.webmall.branch.api.BranchLookup;
import com.webmall.catalog.service.ProductLookup;
import com.webmall.inventory.api.CountDtos.CountLink;
import com.webmall.inventory.api.CountDtos.SnapshotLine;
import com.webmall.inventory.api.CountDtos.SnapshotSummary;
import com.webmall.inventory.api.CountDtos.SnapshotView;
import com.webmall.inventory.domain.InventorySnapshot;
import com.webmall.inventory.domain.InventorySnapshotLine;
import com.webmall.inventory.domain.ReceptionLine;
import com.webmall.inventory.repository.ReceptionLineRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.CompanyContextHolder;
import com.webmall.shared.security.Permission;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class InventorySnapshotService {
    private final AccessPolicy access;
    private final BranchLookup branches;
    private final StockLedger ledger;
    private final EntityManager em;
    private final ProductLookup products;
    private final ReceptionLineRepository lots;

    /** Both callers hold this exclusive lock through the end of their transaction. */
    @Transactional
    public InventorySnapshot capture(Long branch) {
        Long company = access.requireBranchPermission(Permission.STOCK_COUNT_MANAGE, branch).companyId();
        if (branches.activeBranchIds(company, Set.of(branch)).isEmpty()) {
            throw new BusinessRuleException("The branch must exist and be active");
        }
        branches.lockForStockCount(company, branch);
        var snapshot = new InventorySnapshot();
        snapshot.setCompanyId(company);
        snapshot.setBranchId(branch);
        // Match database precision so the count response and subsequent snapshot reads agree.
        snapshot.setTakenAt(Instant.now().truncatedTo(ChronoUnit.MICROS));
        var balances = ledger.postedLots(company, Set.of(branch));
        var reserved = ledger.reservedByLot(company, balances);
        for (var balance : balances) {
            var lot = balance.lot();
            var physical = balance.physicalOnHand(reserved.getOrDefault(lot.getId(), BigDecimal.ZERO));
            if (physical.signum() <= 0) continue;
            var line = new InventorySnapshotLine();
            line.setCompanyId(company);
            line.setBranchId(branch);
            line.setProductId(lot.getProductId());
            line.setReceptionLineId(lot.getId());
            line.setQuantity(physical);
            line.setUnitCost(lot.getUnitCost());
            snapshot.addLine(line);
        }
        em.persist(snapshot);
        return snapshot;
    }

    @Transactional(readOnly = true)
    public List<SnapshotSummary> list(Long branch) {
        var ctx = CompanyContextHolder.require();
        var scope = access.branchScope(Permission.STOCK_COUNT_VIEW);
        if (branch != null) access.requireBranchPermission(Permission.STOCK_COUNT_VIEW, branch);
        // A mutable catalog price is evidence of the historical price only until the next edit.
        return em.createQuery("""
                select s.id, s.branchId, s.takenAt, s.createdBy, count(distinct v.productId), count(l.id),
                       coalesce(sum(l.quantity * l.unitCost), 0),
                       case when count(l.id) = count(p.id) then coalesce(sum(l.quantity * coalesce(v.price,p.salePrice)), 0) else null end
                from InventorySnapshot s left join s.lines l
                left join ProductVariant v on v.id=l.productId
                left join Product p on p.id = v.productId and p.companyId = s.companyId and p.updatedAt <= s.takenAt
                where s.companyId = :company and (:all = true or s.branchId in :ids)
                group by s.id, s.branchId, s.takenAt, s.createdBy order by s.id desc
                """, SnapshotSummary.class).setParameter("company", ctx.companyId())
                .setParameter("all", branch == null && scope.all())
                .setParameter("ids", branch == null ? scope.branchIds() : Set.of(branch)).getResultList();
    }

    @Transactional(readOnly = true)
    public SnapshotView get(Long id) {
        Long company = CompanyContextHolder.require().companyId();
        var snapshot = em.createQuery("from InventorySnapshot s where s.companyId = :company and s.id = :id",
                InventorySnapshot.class).setParameter("company", company).setParameter("id", id)
                .getResultList().stream().findFirst().orElseThrow(() -> new NotFoundException("Inventory snapshot", id));
        access.requireBranchPermission(Permission.STOCK_COUNT_VIEW, snapshot.getBranchId());
        var lines = snapshot.getLines();
        var ids = lines.stream().map(InventorySnapshotLine::getReceptionLineId).toList();
        var reserved = ledger.reservedAt(company, ids, snapshot.getTakenAt());
        var catalog = products.byIds(company, lines.stream().map(InventorySnapshotLine::getProductId).distinct().toList());
        var sources = lots.findByCompanyIdAndIdIn(company, ids).stream()
                .collect(Collectors.toMap(ReceptionLine::getId, Function.identity()));
        var views = lines.stream().map(line -> {
            var lot = sources.get(line.getReceptionLineId());
            var product = catalog.get(line.getProductId());
            boolean unchanged = !product.getCatalogUpdatedAt().isAfter(snapshot.getTakenAt());
            var price = unchanged ? product.getSalePrice() : null;
            var physical = line.getQuantity();
            var held = reserved.getOrDefault(lot.getId(), BigDecimal.ZERO);
            // Older count snapshots stored spendable quantity. Never show a negative reconstructed balance.
            var available = physical.subtract(held);
            if (available.signum() < 0) {
                available = null;
                held = null;
            }
            var cost = line.getUnitCost();
            return new SnapshotLine(line.getId(), product.getId(), product.getName(), product.getSku(),
                    unchanged ? product.getUnit().name() : null, lot.getReception().getId(), lot.getReception().getReference(),
                    lot.getId(), lot.getLotCode(), lot.getExpiryDate(), lot.getQuantityReceived(), physical, held,
                    available, cost, price, physical.multiply(cost), unchanged ? physical.multiply(price) : null,
                    held == null ? null : held.multiply(cost), available == null ? null : available.multiply(cost));
        }).toList();
        var count = em.createQuery("""
                select c.id, c.reference from StockCount c
                where c.companyId = :company and c.branchId = :branch and c.snapshot.id = :id
                """, CountLink.class).setParameter("company", company).setParameter("branch", snapshot.getBranchId())
                .setParameter("id", id).getResultList().stream().findFirst().orElse(null);
        return new SnapshotView(id, snapshot.getBranchId(), snapshot.getTakenAt(), snapshot.getCreatedBy(), count, views);
    }
}
