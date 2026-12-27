package com.webmall.portal;

import com.webmall.company.service.V42__move_company_banners;
import com.webmall.shared.media.MediaStorage;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.Test;

import java.sql.DriverManager;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class BrandingTests {
    @Test
    void failedVerificationPreservesPhotoAndRetryReusesDestination() throws Exception {
        var storage = mock(MediaStorage.class);
        when(storage.enabled()).thenReturn(true);
        var migration = new V42__move_company_banners(storage);
        var context = mock(Context.class);
        var id = UUID.randomUUID();
        String key = "merchants/17/branding/banner/" + id + ".jpg";
        byte[] photo = {1,2,3};
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:branding;MODE=PostgreSQL");
             var sql = connection.createStatement()) {
            when(context.getConnection()).thenReturn(connection);
            sql.execute("create table company(id bigint primary key, banner_key varchar(200))");
            sql.execute("create table company_banner(company_id bigint primary key, photo bytea)");
            sql.execute("insert into company values(17,'" + id + "')");
            sql.execute("insert into company_banner values(17,X'010203')");
            connection.setAutoCommit(false);
            doThrow(new IllegalStateException()).doNothing().when(storage).verify(key, photo);
            assertThatThrownBy(() -> migration.migrate(context)).isInstanceOf(IllegalStateException.class);
            connection.rollback();
            try (var rows = sql.executeQuery("select photo from company_banner")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getBytes(1)).isEqualTo(photo);
            }
            migration.migrate(context);
            verify(storage, times(2)).put(key, photo, "image/jpeg");
            verify(storage, times(2)).verify(key, photo);
            try (var rows = sql.executeQuery("select banner_key from company")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isEqualTo(key);
            }
            assertThatThrownBy(() -> sql.executeQuery("select * from company_banner"))
                    .isInstanceOf(java.sql.SQLException.class);
        }
    }
}
