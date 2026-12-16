package com.webmall.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** A blank or unresolved Railway reference must stop the start-up with a message that names the variable. */
class DatabaseSettingsCheckTests {

    private final DatabaseSettingsCheck check = new DatabaseSettingsCheck();

    private MockEnvironment postgres(String url, String user, String password) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("postgres");
        env.setProperty("spring.datasource.url", url);
        env.setProperty("spring.datasource.username", user);
        env.setProperty("spring.datasource.password", password);
        return env;
    }

    @Test
    void acceptsCompleteSettings() {
        assertThatCode(() -> check.postProcessEnvironment(
                postgres("jdbc:postgresql://db.internal:5432/app?sslmode=require", "u", "p"), null))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsTheEmptyUrlRailwayProducesWhenReferencesDoNotResolve() {
        assertThatThrownBy(() -> check.postProcessEnvironment(postgres("jdbc:postgresql://:/", "", ""), null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB_URL has no host")
                .hasMessageContaining("DB_USERNAME is empty")
                .hasMessageContaining("DB_PASSWORD is empty");
    }

    @Test
    void rejectsAnUndefinedPlaceholder() {
        MockEnvironment env = postgres("${DB_URL}", "u", "p");
        assertThatThrownBy(() -> check.postProcessEnvironment(env, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DB_URL is not set");
    }

    @Test
    void saysWhenTheVariableExistsButIsEmpty() {
        MockEnvironment env = postgres("${DB_URL}", "u", "p");
        env.setProperty("DB_URL", "");
        assertThatThrownBy(() -> check.postProcessEnvironment(env, null))
                .hasMessageContaining("DB_URL is empty");
    }

    @Test
    void saysWhenARailwayReferenceWasNotSubstituted() {
        MockEnvironment env = postgres("${DB_URL}", "u", "p");
        env.setProperty("DB_URL", "jdbc:postgresql://${{Postgress.PGHOST}}:5432/railway");
        assertThatThrownBy(() -> check.postProcessEnvironment(env, null))
                .hasMessageContaining("DB_URL contains an unresolved ${...} reference");
    }

    @Test
    void explainsTheDatabaseUrlFormatWithoutLeakingItsCredentials() {
        assertThatThrownBy(() -> check.postProcessEnvironment(
                postgres("postgresql://alice:secretpw@db.example:5432/railway", "u", "p"), null))
                .hasMessageContaining("DB_URL starts with postgresql:// but JDBC needs jdbc:postgresql://")
                .satisfies(error -> assertThat(error.getMessage()).doesNotContain("secretpw").doesNotContain("alice"));
    }

    @Test
    void rejectsAValueWrappedInQuotesOrSpaces() {
        assertThatThrownBy(() -> check.postProcessEnvironment(
                postgres("\"jdbc:postgresql://db.example:5432/railway\"", "u", "p"), null))
                .hasMessageContaining("DB_URL is wrapped in quotes or contains spaces");
        assertThatThrownBy(() -> check.postProcessEnvironment(
                postgres("jdbc:postgresql://db.example:5432/railway ", "u", "p"), null))
                .hasMessageContaining("DB_URL is wrapped in quotes or contains spaces");
    }

    @Test
    void rejectsAnotherDatabaseKind() {
        assertThatThrownBy(() -> check.postProcessEnvironment(postgres("jdbc:mysql://db:3306/x", "u", "p"), null))
                .hasMessageContaining("DB_URL does not start with jdbc:postgresql://");
    }

    @Test
    void acceptsAPublicProxyUrlWithSslMode() {
        assertThatCode(() -> check.postProcessEnvironment(
                postgres("jdbc:postgresql://yamanote.proxy.rlwy.net:26826/railway?sslmode=require", "u", "p"), null))
                .doesNotThrowAnyException();
    }

    @Test
    void neverPrintsTheValues() {
        assertThatThrownBy(() -> check.postProcessEnvironment(postgres("jdbc:postgresql://:/", "alice", ""), null))
                .satisfies(error -> assertThat(error.getMessage()).doesNotContain("alice"));
    }

    @Test
    void ignoresOtherProfiles() {
        MockEnvironment dev = new MockEnvironment();
        dev.setActiveProfiles("dev");
        dev.setProperty("spring.datasource.url", "jdbc:h2:mem:webmall");
        assertThatCode(() -> check.postProcessEnvironment(dev, null)).doesNotThrowAnyException();
    }
}
