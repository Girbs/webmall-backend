package com.webmall.sales.service;

import com.webmall.catalog.domain.Product;
import com.webmall.identity.api.CustomerLookup.CustomerSummary;
import com.webmall.sales.api.OrderDtos.CustomerInfo;
import com.webmall.sales.api.OrderDtos.CustomerOrderLineView;
import com.webmall.sales.api.OrderDtos.CustomerOrderView;
import com.webmall.sales.api.OrderDtos.OrderLineView;
import com.webmall.sales.api.OrderDtos.OrderView;
import com.webmall.sales.api.OrderDtos.ShippingAddress;
import com.webmall.sales.domain.OrderLine;
import com.webmall.sales.domain.SalesOrder;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Maps an order to what the shopper sees (one line per product) and to what the company sees (one line per lot). */
final class OrderViews {

    private OrderViews() {
    }

    private static com.webmall.sales.api.OrderDtos.Progress progress(SalesOrder o) {
        if (o.getStage()==null) return null;
        return new com.webmall.sales.api.OrderDtos.Progress(o.getStage(),o.getGroupReference(),o.getPickupLocation(),
                o.getReservedUntil(),o.getExpectedReady(),o.getServiceCase(),o.getOrderType(),o.getQuoteRevision(),
                o.getQuotedAt(),o.getValidUntil(),o.getAcceptedAt(),o.getTerms(),o.getDeposit());
    }

    static ShippingAddress address(SalesOrder o) {
        if (o.getShipRecipient() == null) return null;
        return new ShippingAddress(o.getShipRecipient(), o.getShipPhone(), o.getShipLine1(), o.getShipLine2(),
                o.getShipCity(), o.getShipRegion(), o.getShipPostalCode(), o.getShipCountry());
    }

    static CustomerOrderView forCustomer(SalesOrder o, String companyName, Map<Long, Product> products) {
        if (List.of("SERVICE","BOOKING","MIXED").contains(o.getOrderType())) {
            var items = o.getLines().stream().map(l -> new CustomerOrderLineView(l.getProductId(),null,
                    l.getCommercialDescription(),l.getQuantity(),l.getUnitPrice(),l.getLineTotal())).toList();
            return new CustomerOrderView(o.getId(),o.getReference(),o.getCompanyId(),companyName,o.getStatus(),
                    o.getCurrency(),o.isPricesIncludeTax(),o.getTaxRate(),o.getSubtotal(),o.getTaxTotal(),o.getTotal(),
                    null,o.getNotes(),o.getPlacedAt(),o.getCancelledAt(),items,o.getVersion(),progress(o));
        }
        Map<Long, BigDecimal[]> sums = new LinkedHashMap<>();
        Map<Long, BigDecimal> prices = new HashMap<>();
        for (OrderLine line : o.getLines()) {
            BigDecimal[] total = sums.computeIfAbsent(line.getProductId(),
                    k -> new BigDecimal[] {BigDecimal.ZERO, BigDecimal.ZERO});
            total[0] = total[0].add(line.getQuantity());
            total[1] = total[1].add(line.getLineTotal());
            prices.putIfAbsent(line.getProductId(), line.getUnitPrice());
        }
        List<CustomerOrderLineView> lines = sums.entrySet().stream().map(e -> {
            Product p = products.get(e.getKey());
            return new CustomerOrderLineView(e.getKey(), p == null ? null : p.getSku(), p == null ? null : p.getName(),
                    e.getValue()[0], prices.get(e.getKey()), e.getValue()[1]);
        }).toList();
        return new CustomerOrderView(o.getId(), o.getReference(), o.getCompanyId(), companyName, o.getStatus(),
                o.getCurrency(), o.isPricesIncludeTax(), o.getTaxRate(), o.getSubtotal(), o.getTaxTotal(), o.getTotal(),
                address(o), o.getNotes(), o.getPlacedAt(), o.getCancelledAt(), lines, o.getVersion(), progress(o));
    }

    static OrderView forCompany(SalesOrder o, CustomerSummary customer, Map<Long, Product> products) {
        List<OrderLineView> lines = o.getLines().stream().map(l -> {
            Product p = products.get(l.getProductId());
            return new OrderLineView(l.getId(), l.getProductId(), p == null ? null : p.getSku(),
                    l.getCommercialDescription()!=null ? l.getCommercialDescription() : p == null ? null : p.getName(), l.getStockId(), l.getQuantity(), l.getUnitPrice(), l.getUnitCost(),
                    l.getLineTotal());
        }).toList();
        CustomerInfo info = customer == null ? null
                : o.getCheckoutKey()!=null ? new CustomerInfo(customer.id(),customer.fullName().substring(0,1)+"•••",null,null)
                : new CustomerInfo(customer.id(), customer.fullName(), customer.email(), customer.phone());
        return new OrderView(o.getId(), o.getReference(), o.getBranchId(), info, o.getStatus(), o.getCurrency(),
                o.isPricesIncludeTax(), o.getTaxRate(), o.getSubtotal(), o.getTaxTotal(), o.getTotal(), address(o),
                o.getNotes(), o.getPlacedAt(), o.getCancelledAt(), lines, o.getVersion(), progress(o));
    }
}
