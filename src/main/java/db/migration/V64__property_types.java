package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.Connection;
import java.util.ArrayList;

/**
 * Admits PROPERTY as a commercial type and as a category type. The original checks were declared inline, so their
 * generated names differ between H2 and PostgreSQL: find them by definition, then replace them with named checks.
 */
public class V64__property_types extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws Exception {
        var connection = context.getConnection();
        boolean postgres = "PostgreSQL".equals(connection.getMetaData().getDatabaseProductName());
        drop(connection, postgres, "product", "PHYSICAL");
        drop(connection, postgres, "product", "category_type");
        drop(connection, postgres, "product_category", "BUSINESS");
        try (var sql = connection.createStatement()) {
            sql.execute("alter table product add constraint ck_product_commercial_type check(product_type in ('PHYSICAL','SERVICE','DIGITAL','PROPERTY'))");
            sql.execute("alter table product add constraint ck_product_category_kind check(category_type in ('PRODUCT','PROPERTY'))");
            sql.execute("alter table product_category add constraint ck_category_kind check(category_type in ('PRODUCT','BUSINESS','EVENT','PROPERTY'))");
            if (postgres) {
                sql.execute("alter table license drop constraint ck_license_features");
                sql.execute("""
                    alter table license add constraint ck_license_features check (
                        jsonb_typeof(features)='array' and features <@
                        '["PRESENCE","COMMERCE","SERVICES","ENTERTAINMENT","SCHEDULING","INVENTORY","POS","FINANCE","DELIVERY","EVENTS","ANALYTICS","REALESTATE"]'::jsonb)
                    """);
            }
        }
    }

    private static void drop(Connection connection, boolean postgres, String table, String marker) throws Exception {
        String query = postgres
                ? "select conname from pg_constraint where conrelid='" + table + "'::regclass and contype='c' and lower(pg_get_constraintdef(oid)) like lower(?)"
                : "select tc.constraint_name from information_schema.table_constraints tc join information_schema.check_constraints cc "
                    + "on cc.constraint_name=tc.constraint_name and cc.constraint_schema=tc.constraint_schema "
                    + "where lower(tc.table_name)='" + table + "' and tc.constraint_type='CHECK' and lower(cc.check_clause) like lower(?)";
        var names = new ArrayList<String>();
        try (var statement = connection.prepareStatement(query)) {
            // The marker is a literal that only the constraint being replaced contains.
            statement.setString(1, "%" + marker + "%");
            try (var rows = statement.executeQuery()) {
                while (rows.next()) names.add(rows.getString(1));
            }
        }
        try (var sql = connection.createStatement()) {
            for (String name : names) sql.execute("alter table " + table + " drop constraint \"" + name + "\"");
        }
    }
}
