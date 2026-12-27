package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

/** Preserve the previous composite tenant checks without duplicating company_id on a variant. */
public class V40__variant_ownership extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws Exception {
        var connection=context.getConnection();
        if (!"PostgreSQL".equals(connection.getMetaData().getDatabaseProductName())) return;
        try (var sql=connection.createStatement()) {
            sql.execute("""
                create function check_variant_company() returns trigger language plpgsql as $$
                begin
                    if not exists (select 1 from product_variant v join product p on p.id=v.product_id
                        where v.id=new.variant_id and p.company_id=new.company_id) then
                        raise exception 'Invalid variant ownership' using errcode='23503';
                    end if;
                    return new;
                end $$;
                """);
            for (String table : new String[]{"reception_line","order_line","stock_count_item"}) {
                sql.execute("create trigger verify_variant_company before insert or update of variant_id,company_id on " +
                        table + " for each row execute function check_variant_company()");
            }
        }
    }
}
