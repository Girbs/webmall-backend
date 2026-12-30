package com.webmall.sales.service;

import com.webmall.catalog.domain.Product;
import com.webmall.catalog.service.ProductLookup;
import com.webmall.company.api.CompanyView;
import com.webmall.company.api.SaleAmounts;
import com.webmall.identity.api.CustomerLookup.AddressSnapshot;
import com.webmall.inventory.domain.ReceptionLine;
import com.webmall.inventory.service.BranchStockGuard;
import com.webmall.inventory.service.LotBalance;
import com.webmall.inventory.service.Quantities;
import com.webmall.inventory.service.StockLedger;
import com.webmall.sales.api.OrderDtos.OrderLineRequest;
import com.webmall.sales.domain.OrderLine;
import com.webmall.sales.domain.SalesOrder;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.sequence.DocumentNumbers;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Shared FIFO allocation and pricing for online orders and counter sales. */
@Service
class OrderAssembly {
    private static final String PREFIX = "ORD";

    private record Allocation(Long productId, ReceptionLine lot, BigDecimal quantity) {
    }

    private final ProductLookup products;
    private final BranchStockGuard guard;
    private final StockLedger ledger;
    private final DocumentNumbers numbers;

    OrderAssembly(ProductLookup products, BranchStockGuard guard, StockLedger ledger, DocumentNumbers numbers) {
        this.products = products;
        this.guard = guard;
        this.ledger = ledger;
        this.numbers = numbers;
    }

    SalesOrder prepare(CompanyView company, Iterable<Long> branches, List<OrderLineRequest> lines,
                       Long customerId, AddressSnapshot address, String notes, String clientReference) {
        Map<Long, Product> catalogue = products.byIds(company.id(),
                lines.stream().map(OrderLineRequest::productId).toList());
        Map<Long, BigDecimal> wanted = new TreeMap<>();
        for (OrderLineRequest line : lines) {
            Product product = catalogue.get(line.productId());
            if (product == null) {
                throw new NotFoundException("Product", line.productId());
            }
            if (!"PHYSICAL".equals(product.getProductType()) || !product.isActive() || !(address == null ? product.isInStore() : product.isOnline())) {
                throw new BusinessRuleException(product.getName() + " is not available");
            }
            if (product.getSalePrice().signum() <= 0) {
                throw new BusinessRuleException(product.getName() + " has no sale price and cannot be ordered");
            }
            wanted.merge(product.getId(), Quantities.forProduct(product, line.quantity()), BigDecimal::add);
        }

        for (Long branch : branches) {
            var found = tryBranch(company.id(), branch, wanted);
            if (found.isPresent()) {
                return assemble(customerId, company, branch, found.get(), address, catalogue, notes, clientReference);
            }
        }
        throw new BusinessRuleException("Insufficient stock at a single branch or a stock count is open. Reduce quantities or split this seller’s items into separate orders.");
    }

    private OrderLine addPhysical(SalesOrder order,Allocation a,BigDecimal price,long parent,String description) {
        OrderLine line = new OrderLine();
        line.setCompanyId(order.getCompanyId());
        line.setBranchId(order.getBranchId());
        line.setProductId(a.productId());
        line.setStockId(a.lot().getId());
        line.setCatalogProductId(parent);
        line.setCommercialDescription(description);
        line.setQuantity(a.quantity());
        line.setUnitPrice(price);
        line.setUnitCost(a.lot().getUnitCost());
        line.setLineTotal(com.webmall.shared.domain.MinorUnits.round(a.quantity().multiply(price), order.getCurrency()));
        order.addLine(line);
        return line;
    }

    void allocateMerchandise(SalesOrder order, List<ServiceOrders.Item> items) {
        var wanted = new TreeMap<Long, BigDecimal>();
        var selected = new java.util.HashMap<Long, ServiceOrders.Item>();
        var catalogue = products.byIds(order.getCompanyId(),items.stream().map(ServiceOrders.Item::variantId).toList());
        for (var item : items) {
            var product = catalogue.get(item.variantId());
            if (product==null || !"PHYSICAL".equals(product.getProductType()) || !product.isActive()
                    || !product.isOnline() || product.getSalePrice().signum()<=0
                    || selected.put(item.variantId(),item)!=null)
                throw new BusinessRuleException("Select each eligible physical item once");
            wanted.put(item.variantId(),Quantities.forProduct(product,item.quantity()));
        }
        var lots=tryBranch(order.getCompanyId(),order.getBranchId(),wanted)
                .orElseThrow(() -> new BusinessRuleException("Not enough available stock at this location"));
        for (var lot : lots) {
            var item=selected.get(lot.productId());
            addPhysical(order,lot,item.price(),catalogue.get(lot.productId()).getParentId(),item.description());
        }
    }

    void assignReference(SalesOrder order) {
        order.setReference(numbers.next(order.getCompanyId(), PREFIX));
    }

    private SalesOrder assemble(Long customerId, CompanyView company, Long branchId, List<Allocation> allocations,
                                AddressSnapshot address, Map<Long, Product> catalogue, String notes,
                                String clientReference) {
        SalesOrder order = new SalesOrder();
        order.setCompanyId(company.id());
        order.setBranchId(branchId);
        order.setCustomerId(customerId);
        order.setClientReference(clientReference);
        order.setCurrency(company.currency());
        order.setPricesIncludeTax(company.pricesIncludeTax());
        order.setTaxRate(company.defaultTaxRate());
        if (address != null) {
            order.setCustomerAddressId(address.id());
            order.setShipRecipient(address.recipientName());
            order.setShipPhone(address.phone());
            order.setShipLine1(address.addressLine1());
            order.setShipLine2(address.addressLine2());
            order.setShipCity(address.city());
            order.setShipRegion(address.region());
            order.setShipPostalCode(address.postalCode());
            order.setShipCountry(address.country());
        }
        order.setNotes(notes == null || notes.isBlank() ? null : notes.trim());
        order.setPlacedAt(Instant.now());

        BigDecimal subtotal = BigDecimal.ZERO;
        for (Allocation a : allocations) {
            BigDecimal price = catalogue.get(a.productId()).getSalePrice().setScale(Quantities.SCALE, RoundingMode.HALF_UP);
            OrderLine line = addPhysical(order,a,price,catalogue.get(a.productId()).getParentId(),catalogue.get(a.productId()).getName());
            subtotal = subtotal.add(line.getLineTotal());
        }
        var amounts = SaleAmounts.ofOrder(subtotal, company);
        order.setSubtotal(subtotal);
        order.setTaxTotal(amounts.tax());
        order.setTotal(amounts.total());
        if (customerId != null) assignReference(order);
        return order;
    }

    /**
     * Tries to take every wanted product from one branch, oldest lots first. Answers empty, having written nothing,
     * when the branch is being counted or cannot supply it all. Products are locked in ascending id order.
     */
    private Optional<List<Allocation>> tryBranch(Long companyId, Long branchId, Map<Long, BigDecimal> wanted) {
        if (!guard.tryEnter(companyId, branchId)) {
            return Optional.empty();
        }
        List<Allocation> taken = new ArrayList<>();
        for (Map.Entry<Long, BigDecimal> entry : wanted.entrySet()) {
            BigDecimal remaining = entry.getValue();
            for (LotBalance balance : ledger.lockAndBalance(companyId, branchId, entry.getKey())) {
                if (remaining.signum() == 0) {
                    break;
                }
                if (balance.isEmpty()) {
                    continue;
                }
                BigDecimal take = balance.onHand().min(remaining);
                taken.add(new Allocation(entry.getKey(), balance.lot(), take));
                remaining = remaining.subtract(take);
            }
            if (remaining.signum() > 0) {
                return Optional.empty();
            }
        }
        return Optional.of(taken);
    }

}
