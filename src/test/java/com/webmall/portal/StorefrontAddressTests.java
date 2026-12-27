package com.webmall.portal;

import com.webmall.company.service.StorefrontAddress;
import db.migration.V38__storefront_addresses;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.Test;
import java.sql.DriverManager;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class StorefrontAddressTests {
    @Test void backfillRespectsExistingAddressesAndCompanyOrder() throws Exception {
        try (var db = DriverManager.getConnection("jdbc:h2:mem:addresses;MODE=PostgreSQL");
             var sql = db.createStatement()) {
            sql.execute("create table company(id bigint primary key,display_name varchar,storefront_slug varchar(80) unique)");
            sql.execute("insert into company values(2,'Café Plus',null),(1,'Cafe Plus',''),(3,'Custom','cafe-plus'),(4,'Admin',null)");
            var context = mock(Context.class);
            when(context.getConnection()).thenReturn(db);
            new V38__storefront_addresses().migrate(context);
            try (var rows = sql.executeQuery("select storefront_slug from company order by id")) {
                for (var expected : java.util.List.of("cafe-plus-2","cafe-plus-3","cafe-plus","admin-2")) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isEqualTo(expected);
                }
            }
        }
    }

    @Test void boundsAndFallback() {
        assertThat(StorefrontAddress.allocate("A".repeat(100), slug -> !slug.endsWith("-2")))
                .isEqualTo("a".repeat(78)+"-2");
        assertThat(StorefrontAddress.allocate("東京", slug -> false)).isEqualTo("shop");
    }
}
