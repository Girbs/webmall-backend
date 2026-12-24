package com.webmall.bootstrap;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:merchant_demo_test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH",
        "spring.jpa.show-sql=false"
})
@ActiveProfiles({"dev", "demo"})
class MerchantDemoTests {
    @Autowired MerchantDemo demo;
    @Autowired JdbcTemplate jdbc;

    @Test
    void restartKeepsOneConsistentDemo() {
        demo.run(new DefaultApplicationArguments());
        assertThat(jdbc.queryForObject("select display_name from company", String.class)).isEqualTo("Algo Leaders");
        assertThat(jdbc.queryForObject("select count(*) from sales_order", Integer.class)).isEqualTo(66);
        assertThat(jdbc.queryForObject("""
                select count(*) from sales_order o where
                o.subtotal <> (select sum(line_total) from order_line where order_id = o.id)
                or o.total <> o.subtotal + o.tax_total
                or (select coalesce(sum(amount),0) from payment where order_id=o.id and status='RECEIVED')
                  > case when o.status='CANCELLED' then 0 else o.total end
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                select count(*) from order_line l join sales_order o on l.order_id=o.id
                where (select coalesce(sum(quantity),0) from shipment_line where order_line_id=l.id)
                  > case when o.status='CANCELLED' then 0 else l.quantity end
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                select count(*) from reception_line l join reception r on r.id=l.reception_id
                where r.status='POSTED' and l.quantity_received <
                  (select coalesce(sum(i.quantity),0) from stock_adjustment_item i where i.source_stock_id=l.id)
                  + (select coalesce(sum(t.quantity),0) from stock_transfer_line t join stock_transfer x
                     on x.id=t.transfer_id where t.source_stock_id=l.id and x.status<>'CANCELLED')
                  + (select coalesce(sum(i.quantity),0) from order_line i join sales_order o
                     on o.id=i.order_id where i.stock_id=l.id and o.status<>'CANCELLED')
                """, Integer.class)).isZero();
    }
}
