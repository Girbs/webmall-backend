package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Update custom PostgreSQL license bundles as well as the built-in licenses. */
public class V58__service_features extends BaseJavaMigration {
    @Override public void migrate(Context context) throws Exception {
        var connection = context.getConnection();
        if (!"PostgreSQL".equals(connection.getMetaData().getDatabaseProductName())) return;
        try (var sql = connection.createStatement()) {
            sql.execute("""
                update license set features=(features - 'ENTERTAINMENT') ||
                    case when jsonb_exists(features,'SERVICES') then '[]'::jsonb else '["SERVICES"]'::jsonb end
                where jsonb_exists(features,'ENTERTAINMENT')
                """);
            sql.execute("""
                alter table license add constraint ck_retired_entertainment
                check (not jsonb_exists(features,'ENTERTAINMENT') and (code<>'ENTERTAINMENT' or not active))
                """);
        }
    }
}
