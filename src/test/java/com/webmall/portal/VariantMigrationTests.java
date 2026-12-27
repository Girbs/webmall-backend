package com.webmall.portal;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.assertThat;

class VariantMigrationTests {
    @Test void populatedV38KeepsTheOriginalLotAndSnapshot() {
        var ds=new DriverManagerDataSource("jdbc:h2:mem:before_variants;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1","sa","");
        Flyway.configure().dataSource(ds).target("38").load().migrate();
        var db=new JdbcTemplate(ds);
        db.update("""
            insert into company(id,legal_name,display_name,merchant_type,business_category,email,country,currency,timezone,
             sells_online,storefront_slug,created_at,updated_at) values
            (1,'Shop','Shop','ENTERPRISE','RETAIL','a@example.test','CA','CAD','UTC',true,'shop',now(),now())
            """);
        db.update("insert into branch(id,company_id,code,name,branch_type,created_at,updated_at) values(1,1,'ONE','Home','HEADQUARTERS',now(),now())");
        db.update("insert into product(id,company_id,sku,name,sale_price,created_at,updated_at) values(9,1,'OLD','Legacy',12.55,now(),now())");
        db.update("insert into reception(id,company_id,branch_id,reference,status,received_at,created_at,updated_at) values(1,1,1,'R','POSTED',now(),now(),now())");
        db.update("insert into reception_line(id,company_id,branch_id,reception_id,product_id,quantity_received,unit_cost,created_at,updated_at) values(4,1,1,1,9,100,2.35,now(),now())");
        db.update("insert into inventory_snapshot(id,company_id,branch_id,taken_at,created_at,updated_at) values(1,1,1,now(),now(),now())");
        db.update("insert into inventory_snapshot_line(company_id,branch_id,snapshot_id,product_id,reception_line_id,quantity,unit_cost,created_at,updated_at) values(1,1,1,9,4,75,2.35,now(),now())");
        db.update("""
            insert into sales_order(id,company_id,branch_id,reference,currency,prices_include_tax,tax_rate,subtotal,tax_total,total,
            checkout_key,placed_at,created_at,updated_at) values(1,1,1,'O','CAD',false,0,313.75,0,313.75,'walk-in',now(),now(),now())
            """);
        db.update("""
            insert into order_line(company_id,branch_id,order_id,product_id,stock_id,quantity,unit_price,unit_cost,line_total,created_at,updated_at)
            values(1,1,1,9,4,25,12.55,2.35,313.75,now(),now())
            """);
        db.update("insert into stock_count(id,company_id,branch_id,snapshot_id,reference,created_at,updated_at) values(1,1,1,1,'COUNT',now(),now())");
        db.update("""
            insert into stock_count_item(company_id,branch_id,stock_count_id,product_id,system_quantity,created_at,updated_at)
            values(1,1,1,9,75,now(),now())
            """);
        Flyway.configure().dataSource(ds).load().migrate();
        assertThat(db.queryForObject("""
            select count(*) from order_line o join stock_count_item i on i.variant_id=o.variant_id
            join lot_outflow m on m.stock_id=o.stock_id
            where o.variant_id=9 and o.stock_id=4 and m.quantity=25 and o.line_total=313.75
            and i.counted_quantity is null and i.system_quantity=75
            """,Integer.class)).isOne();
        assertThat(db.queryForObject("""
            select count(*) from inventory_snapshot_line s join reception_line l on l.id=s.reception_line_id
            join product_variant v on v.id=l.variant_id and v.id=s.variant_id join product p on p.id=v.product_id
            where v.id=9 and p.id=9 and v.sku='OLD' and p.sale_price=12.55 and l.quantity_received=100
            and s.quantity=75 and s.unit_cost=2.35 and l.unit_cost=2.35
            """,Integer.class)).isOne();
    }
}
