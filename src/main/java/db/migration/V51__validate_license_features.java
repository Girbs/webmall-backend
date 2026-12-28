package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** PostgreSQL JSONB operators are unavailable in the H2 test dialect. */
public class V51__validate_license_features extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws Exception {
        var connection=context.getConnection();
        if (!"PostgreSQL".equals(connection.getMetaData().getDatabaseProductName())) return;
        try (var statement=connection.createStatement()) {
            statement.execute("""
                alter table license add constraint ck_license_features check (
                    jsonb_typeof(features)='array' and features <@
                    '["PRESENCE","COMMERCE","SERVICES","ENTERTAINMENT","SCHEDULING","INVENTORY","POS","FINANCE","DELIVERY","EVENTS","ANALYTICS"]'::jsonb)
                """);
            statement.execute("""
                create or replace view company_feature as
                select distinct a.company_id, f.code from active_license a
                join license f on jsonb_exists(a.features, f.code)
                """);
        }
    }
}
