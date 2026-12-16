package com.webmall.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Profiles;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Fails the start-up with ONE readable message when the 'postgres' profile has no usable database settings.
 * Without it a blank value only shows up as a dozen pool warnings and "Driver ... claims to not accept jdbcUrl".
 * Values are never printed (only whether they are usable), so no credential can leak into the logs.
 */
public class DatabaseSettingsCheck implements EnvironmentPostProcessor, Ordered {

    private static final Pattern JDBC_POSTGRES_URL = Pattern.compile("^jdbc:postgresql://[^/:?\\s]+(:\\d+)?/[^/?\\s]+.*$");

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.acceptsProfiles(Profiles.of("postgres"))) {
            return;
        }
        List<String> problems = new ArrayList<>();

        String url = read(environment, "spring.datasource.url");
        if (url == null) {
            problems.add("DB_URL is not set");
        } else if (!JDBC_POSTGRES_URL.matcher(url.trim()).matches()) {
            problems.add("DB_URL has no host, port or database name (it must look like "
                    + "jdbc:postgresql://<host>:<port>/<database>)");
        }
        if (isBlank(read(environment, "spring.datasource.username"))) {
            problems.add("DB_USERNAME is empty");
        }
        if (isBlank(read(environment, "spring.datasource.password"))) {
            problems.add("DB_PASSWORD is empty");
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Database configuration is unusable for the 'postgres' profile: "
                    + String.join("; ", problems) + ". On Railway these must be references to the database service "
                    + "(for example ${{Postgres.PGHOST}}); an empty value means the reference did not resolve. "
                    + "See DEPLOYMENT.md, section 2.");
        }
    }

    private static String read(ConfigurableEnvironment environment, String key) {
        try {
            return environment.getProperty(key);
        } catch (IllegalArgumentException unresolvedPlaceholder) {
            return null; // e.g. ${DB_URL} with no DB_URL defined
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** Run after the configuration files (and so the active profiles) have been loaded. */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
