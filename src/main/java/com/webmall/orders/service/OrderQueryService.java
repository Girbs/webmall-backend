package com.webmall.orders.service;

import com.webmall.location.api.LocationView;
import com.webmall.orders.api.OrderStats;
import com.webmall.orders.api.OrderSummary;
import com.webmall.orders.domain.Fulfilment;
import com.webmall.orders.domain.OrderStatus;
import com.webmall.orders.domain.SalesOrder;
import com.webmall.orders.repository.SalesOrderRepository;
import com.webmall.shared.api.PageView;
import com.webmall.shared.finance.Money;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Lists and headline numbers of the orders the caller may see (their own locations only). */
@Service
@Transactional(readOnly = true)
public class OrderQueryService {

    private final SalesOrderRepository orders;
    private final OrderViews views;
    private final OrderSupport support;
    private final AccessPolicy accessPolicy;

    public OrderQueryService(SalesOrderRepository orders, OrderViews views, OrderSupport support,
                             AccessPolicy accessPolicy) {
        this.orders = orders;
        this.views = views;
        this.support = support;
        this.accessPolicy = accessPolicy;
    }

    /** Newest first. */
    public PageView<OrderSummary> list(Long locationId, OrderStatus status, Fulfilment fulfilment, String search,
                                       int page, int size) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.ORDER_VIEW);
        Map<Long, LocationView> places = support.readable(ctx, locationId);
        int safeSize = Math.min(Math.max(size, 1), 100);
        if (places.isEmpty()) {
            return new PageView<>(List.of(), 0, safeSize, 0, 0);
        }
        String pattern = "%" + (search == null ? "" : search.trim().toLowerCase(Locale.ROOT)) + "%";
        Page<SalesOrder> found = orders.search(ctx.merchantId(), places.keySet(), locationId, status, fulfilment,
                pattern, PageRequest.of(Math.max(page, 0), safeSize));
        return new PageView<>(views.summaries(ctx, found.getContent()), found.getNumber(), found.getSize(),
                found.getTotalElements(), found.getTotalPages());
    }

    public OrderStats stats(Long locationId) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.ORDER_VIEW);
        Map<Long, LocationView> places = support.readable(ctx, locationId);
        List<OrderStats.StatusTotal> statuses = new ArrayList<>();
        BigDecimal unpaid = Money.zero();
        if (!places.isEmpty()) {
            for (Object[] row : orders.totalsByStatus(ctx.merchantId(), places.keySet(), locationId)) {
                statuses.add(new OrderStats.StatusTotal(((OrderStatus) row[0]).name(), ((Number) row[1]).longValue(),
                        Money.round(new BigDecimal(row[2].toString()))));
            }
            unpaid = Money.round(orders.unpaidTotal(ctx.merchantId(), places.keySet(), locationId));
        }
        return new OrderStats(support.merchant(ctx.merchantId()).currency(), statuses, unpaid);
    }
}
