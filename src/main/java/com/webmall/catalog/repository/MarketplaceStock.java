package com.webmall.catalog.repository;

/** Shared by the public catalog and the merchant's private listing check. */
public final class MarketplaceStock {
    private MarketplaceStock() {}

    public static final String BY_PRODUCT = """
            select l.product_id, l.company_id,
                   sum(case when b.status='ACTIVE' and counted.branch_id is null
                       then l.quantity_received-coalesce(m.spent,0) else 0 end) as available,
                   count(case when b.status='ACTIVE' then 1 end) as active_lots,
                   count(case when b.status='ACTIVE' and counted.branch_id is not null
                       and l.quantity_received>coalesce(m.spent,0) then 1 end) as frozen_lots
            from reception_line l
            join reception r on r.id=l.reception_id and r.company_id=l.company_id and r.branch_id=l.branch_id
            join branch b on b.id=l.branch_id and b.company_id=l.company_id
            left join (select company_id,stock_id,sum(quantity) spent from lot_outflow
                       group by company_id,stock_id) m on m.stock_id=l.id and m.company_id=l.company_id
            left join (select distinct company_id,branch_id from stock_count where status='OPEN') counted
                       on counted.company_id=l.company_id and counted.branch_id=l.branch_id
            where r.status='POSTED'
            """;
    public static final String GROUP = " group by l.product_id,l.company_id ";
}
