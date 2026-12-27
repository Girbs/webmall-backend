package db.migration;

import com.webmall.company.service.StorefrontAddress;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.util.HashSet;
import java.util.LinkedHashMap;

public class V38__storefront_addresses extends BaseJavaMigration {
    @Override
    public void migrate(Context context) throws Exception {
        var connection = context.getConnection();
        var taken = new HashSet<String>();
        var missing = new LinkedHashMap<Long,String>();
        try (var query = connection.createStatement();
             var rows = query.executeQuery("select id, display_name, storefront_slug from company order by id")) {
            while (rows.next()) {
                String slug = rows.getString(3);
                if (slug == null || slug.isBlank()) missing.put(rows.getLong(1), rows.getString(2));
                else taken.add(slug);
            }
        }
        try (var update = connection.prepareStatement("update company set storefront_slug=? where id=?")) {
            for (var row : missing.entrySet()) {
                String slug = StorefrontAddress.allocate(row.getValue(), taken::contains);
                taken.add(slug);
                update.setString(1, slug);
                update.setLong(2, row.getKey());
                update.addBatch();
            }
            update.executeBatch();
        }
        try (var statement = connection.createStatement()) {
            statement.execute("alter table company alter column storefront_slug set not null");
        }
    }
}
