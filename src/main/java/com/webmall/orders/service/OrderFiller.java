package com.webmall.orders.service;

import com.webmall.catalog.api.VariantPricing;
import com.webmall.catalog.api.VariantRef;
import com.webmall.merchant.api.MerchantView;
import com.webmall.orders.api.OrderRequest;
import com.webmall.orders.domain.Fulfilment;
import com.webmall.orders.domain.OrderChannel;
import com.webmall.orders.domain.SalesOrder;
import com.webmall.orders.domain.SalesOrderLine;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.ForbiddenException;
import com.webmall.shared.finance.LineAmounts;
import com.webmall.shared.finance.Money;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Copies an order form into an order: customer, lines and totals. Quantities are whole and positive and a variant may
 * appear once. Unknown, archived or inactive variants are refused. Missing prices default to the catalog and missing tax
 * rates to the business default; a different value is an override, which only people who manage the catalog may make.
 */
@Component
class OrderFiller {

    private final OrderSupport support;

    OrderFiller(OrderSupport support) {
        this.support = support;
    }

    void fill(MerchantContext ctx, MerchantView merchant, SalesOrder o, OrderRequest request) {
        Fulfilment fulfilment = request.fulfilment() == null ? Fulfilment.PICKUP : request.fulfilment();
        String address = OrderSupport.clean(request.deliveryAddress());
        if (fulfilment == Fulfilment.DELIVERY && address == null) {
            throw new BusinessRuleException("Enter the delivery address for an order that is delivered");
        }
        o.setChannel(request.channel() == null ? OrderChannel.ONLINE : request.channel());
        o.setFulfilment(fulfilment);
        o.setCustomerName(request.customerName().trim());
        o.setCustomerEmail(OrderSupport.clean(request.customerEmail()));
        o.setCustomerPhone(OrderSupport.clean(request.customerPhone()));
        o.setDeliveryAddress(fulfilment == Fulfilment.DELIVERY ? address : null);
        o.setNotes(OrderSupport.clean(request.notes()));

        Set<Long> seen = new HashSet<>();
        for (OrderRequest.Line line : request.lines()) {
            if (!seen.add(line.variantId())) {
                throw new BusinessRuleException("The same item is on this order twice; merge the quantities");
            }
        }
        Map<Long, VariantRef> refs = support.sellableVariants(ctx.merchantId(), seen);
        Map<Long, VariantPricing> prices = support.pricing(ctx.merchantId(), seen);
        BigDecimal defaultRate = merchant.defaultTaxRate() == null ? BigDecimal.ZERO : merchant.defaultTaxRate();
        // what the order already had, so an unchanged price or rate is never mistaken for an override
        Map<Long, SalesOrderLine> earlier = new HashMap<>();
        o.getLines().forEach(l -> earlier.put(l.getVariantId(), l));
        o.getLines().clear();
        LineAmounts sum = LineAmounts.zero();
        int position = 0;
        for (OrderRequest.Line input : request.lines()) {
            VariantRef ref = refs.get(input.variantId());
            VariantPricing listed = prices.get(input.variantId());
            SalesOrderLine before = earlier.get(input.variantId());
            BigDecimal price = chosen(ctx, ref, input.unitPrice(), listed == null ? null : listed.price(),
                    before == null ? null : before.getUnitPrice(), "price");
            BigDecimal rate = chosen(ctx, ref, input.taxRate(), defaultRate,
                    before == null ? null : before.getTaxRate(), "tax rate");
            LineAmounts amounts = LineAmounts.of(price, input.quantity(), rate, o.isPricesIncludeTax());
            SalesOrderLine line = new SalesOrderLine(ctx.merchantId(), ref.variantId(), ref.sku(), ref.productName(),
                    OrderSupport.clean(ref.optionLabel()));
            line.setPosition(position++);
            line.setQuantity(input.quantity());
            line.setUnitPrice(Money.round(price));
            line.setTaxRate(rate);
            line.setLineNet(amounts.net());
            line.setLineTax(amounts.tax());
            line.setLineTotal(amounts.total());
            o.addLine(line);
            sum = sum.plus(amounts);
        }
        o.setSubtotalNet(sum.net());
        o.setTaxTotal(sum.tax());
        o.setTotal(sum.total());
    }

    /**
     * A missing value means the default. A value that equals the default or what the order already had is not a
     * change. Anything else is an override, which needs the catalog permission.
     */
    private static BigDecimal chosen(MerchantContext ctx, VariantRef ref, BigDecimal given, BigDecimal fallback,
                                     BigDecimal current, String what) {
        if (given == null) {
            if (fallback == null) {
                throw new BusinessRuleException("Enter a " + what + " for " + ref.sku());
            }
            return fallback;
        }
        boolean unchanged = (fallback != null && given.compareTo(fallback) == 0)
                || (current != null && given.compareTo(current) == 0);
        if (!unchanged && !ctx.can(Permission.CATALOG_MANAGE)) {
            throw new ForbiddenException("Your role cannot change the " + what + " of " + ref.sku() + " on an order");
        }
        return given;
    }
}
