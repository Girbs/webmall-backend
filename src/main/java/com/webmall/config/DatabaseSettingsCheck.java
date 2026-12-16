package com.webmall.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Profiles;
import org.springframework.core.env.PropertySource;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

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
            problems.add("DB_URL " + explainUnresolved(raw(environment, "DB_URL")));
        } else {
            String urlProblem = explainUrl(url);
            if (urlProblem != null) {
                problems.add("DB_URL " + urlProblem);
            }
        }
        checkText(environment, "DB_USERNAME", "spring.datasource.username", problems);
        checkText(environment, "DB_PASSWORD", "spring.datasource.password", problems);

        if (!problems.isEmpty()) {
            throw new IllegalStateException("Database configuration is unusable for the 'postgres' profile: "
                    + String.join("; ", problems) + ". Values are never printed here. Set DB_URL, DB_USERNAME and "
                    + "DB_PASSWORD on the service (see DEPLOYMENT.md, section 2)."
                    + describeContainer(environment.getSystemEnvironment()));
        }
    }

    /**
     * Names only, never values: tells the operator which service and environment this container belongs to and
     * which database-like variables actually reached it, so "I set them" can be checked against "they arrived".
     */
    static String describeContainer(Map<String, Object> env) {
        List<String> databaseLike = env.keySet().stream()
                .filter(name -> {
                    String upper = name.trim().toUpperCase(Locale.ROOT);
                    return upper.startsWith("DB") || upper.startsWith("PG") || upper.startsWith("DATABASE")
                            || upper.startsWith("POSTGRES") || upper.startsWith("JDBC")
                            || upper.startsWith("SPRING_DATASOURCE");
                })
                .sorted()
                .map(name -> "'" + name + "'")
                .toList();
        List<String> expected = Stream.of("PORT", "SPRING_PROFILES_ACTIVE", "SERVER_FORWARD_HEADERS_STRATEGY")
                .filter(env::containsKey)
                .toList();
        return " This container: service=" + label(env.get("RAILWAY_SERVICE_NAME"))
                + ", environment=" + label(env.get("RAILWAY_ENVIRONMENT_NAME"))
                + "; variables named like DB*/PG*/DATABASE*/POSTGRES*/JDBC*: "
                + (databaseLike.isEmpty() ? "none" : String.join(", ", databaseLike))
                + "; other expected variables present: " + (expected.isEmpty() ? "none" : String.join(", ", expected))
                + ".";
    }

    private static String label(Object value) {
        return value == null ? "unknown" : "'" + value + "'";
    }

    /** Describes what is wrong with a value that resolved to text; null when the URL is usable. */
    private static String explainUrl(String url) {
        // Deliberately not trimmed: the driver receives the value exactly as stored, so a stray space is a real fault.
        String value = url;
        if (value.isBlank()) {
            return "is empty";
        }
        if (value.startsWith("postgresql://") || value.startsWith("postgres://")) {
            return "starts with postgresql:// but JDBC needs jdbc:postgresql://<host>:<port>/<database> "
                    + "(that is the DATABASE_URL format, which the driver cannot read)";
        }
        if (value.startsWith("\"") || value.startsWith("'") || value.endsWith("\"") || value.endsWith("'")
                || value.chars().anyMatch(Character::isWhitespace)) {
            return "is wrapped in quotes or contains spaces; enter the value without quotes or spaces";
        }
        if (!value.startsWith("jdbc:postgresql://")) {
            return "does not start with jdbc:postgresql://";
        }
        if (!JDBC_POSTGRES_URL.matcher(value).matches()) {
            return "has no host, port or database name (it must look like "
                    + "jdbc:postgresql://<host>:<port>/<database>)";
        }
        return null;
    }

    private static void checkText(ConfigurableEnvironment environment, String envName, String key,
                                  List<String> problems) {
        String value = read(environment, key);
        if (value == null) {
            problems.add(envName + " " + explainUnresolved(raw(environment, envName)));
        } else if (value.isBlank()) {
            problems.add(envName + " is empty");
        }
    }

    /** Explains why a ${ENV} placeholder could not be resolved, using only the shape of the raw value. */
    private static String explainUnresolved(String raw) {
        if (raw == null) {
            return "is not set";
        }
        if (raw.isBlank()) {
            return "is set but empty";
        }
        if (raw.contains("${")) {
            return "contains an unresolved ${...} reference (Railway did not substitute it: "
                    + "check the service and variable names inside the braces, or type the plain value instead)";
        }
        return "could not be resolved";
    }

    private static String read(ConfigurableEnvironment environment, String key) {
        try {
            return environment.getProperty(key);
        } catch (IllegalArgumentException unresolvedPlaceholder) {
            return null; // e.g. ${DB_URL} with no DB_URL defined
        }
    }

    /** The unresolved value of a property, taken from the first source that defines it. */
    private static String raw(ConfigurableEnvironment environment, String name) {
        for (PropertySource<?> source : environment.getPropertySources()) {
            Object value = source.getProperty(name);
            if (value != null) {
                return value.toString();
            }
        }
        return null;
    }

    /** Run after the configuration files (and so the active profiles) have been loaded. */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }
}
