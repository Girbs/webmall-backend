package com.webmall.portal;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;

import java.sql.DriverManager;

import static org.assertj.core.api.Assertions.assertThat;

class ServiceLicenseMigrationTests {
    @Test void preservesIndependentTermsAndSuspensions() throws Exception {
        try (var db = DriverManager.getConnection("jdbc:h2:mem:terms;MODE=PostgreSQL");
             var sql = db.createStatement()) {
            sql.execute("""
                create table company(id bigint primary key, offers_services boolean, sells_online boolean,
                  sells_in_store boolean, constraint ck_company_channel check(id>0))
                """);
            sql.execute("create table product(company_id bigint)");
            ScriptUtils.executeSqlScript(db,new ClassPathResource("db/migration/V47__business_presence_and_licenses.sql"));
            sql.execute("insert into company(id) values(1),(2),(3),(4),(5)");
            sql.execute("""
                insert into company_license(company_id,license_id,status,start_at,end_at)
                select c.id,l.id,case when c.id=2 then 'SUSPENDED' else 'ACTIVE' end,
                  timestamp '2020-01-01',case when c.id=3 then timestamp '2021-01-01' else timestamp '2090-01-01' end
                from company c cross join license l where l.code='ENTERTAINMENT'
                """);
            sql.execute("""
                insert into company_license(company_id,license_id,status,start_at)
                select c.id,l.id,'ACTIVE',case when c.id=4 then timestamp '2095-01-01' else timestamp '2020-01-01' end
                from company c cross join license l where c.id in (4,5) and l.code='SERVICES'
                """);
            ScriptUtils.executeSqlScript(db,new ClassPathResource("db/migration/V57__consolidate_entertainment.sql"));
            try (var rows=sql.executeQuery("select company_id,code from company_feature order by company_id")) {
                for (int company : new int[]{1,4,5}) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getInt(1)).isEqualTo(company);
                    assertThat(rows.getString(2)).isEqualTo("SERVICES");
                }
                assertThat(rows.next()).isFalse();
            }
            sql.execute("update migrated_service_term set superseded=true");
            try (var rows=sql.executeQuery("select * from company_feature where company_id=4")) {
                assertThat(rows.next()).isFalse();
            }
        }
    }
}
