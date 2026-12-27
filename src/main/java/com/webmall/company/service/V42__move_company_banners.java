package com.webmall.company.service;

import com.webmall.shared.media.MediaStorage;
import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;
import org.springframework.stereotype.Component;
import java.util.UUID;

@Component
public class V42__move_company_banners extends BaseJavaMigration {
    private final MediaStorage storage;

    public V42__move_company_banners(MediaStorage storage) {
        this.storage = storage;
    }

    @Override
    public void migrate(Context context) throws Exception {
        var connection = context.getConnection();
        try (var statement = connection.createStatement();
             var update = connection.prepareStatement("update company set banner_key=? where id=?")) {
            if (connection.getMetaData().getDatabaseProductName().equals("PostgreSQL"))
                statement.execute("lock table company, company_banner in access exclusive mode");
            statement.setFetchSize(8);
            try (var rows = statement.executeQuery("""
                    select c.id,c.banner_key,b.photo from company c left join company_banner b on b.company_id=c.id
                    where c.banner_key is not null or b.company_id is not null
                    """)) {
                while (rows.next()) {
                    long company = rows.getLong(1);
                    byte[] photo = rows.getBytes(3);
                    if (!storage.enabled() || photo == null || photo.length == 0)
                        throw new IllegalStateException("Cannot migrate company banner. Check signed storage and legacy photo.");
                    // Stable destination for retries after a failed migration.
                    var id = rows.getString(2) == null ? UUID.nameUUIDFromBytes(photo) : UUID.fromString(rows.getString(2));
                    String key = StorefrontBanner.key(company, false, id);
                    storage.put(key, photo, "image/jpeg");
                    storage.verify(key, photo);
                    update.setString(1, key);
                    update.setLong(2, company);
                    if (update.executeUpdate() != 1) throw new IllegalStateException("Missing company for banner");
                }
            }
            statement.execute("drop table company_banner");
        }
    }
}
