package com.krikbuzz.config;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Normalizes the {@code DATABASE_URL} environment variable before Spring Boot
 * creates the datasource.
 *
 * <p>
 * Spring Boot requires {@code spring.datasource.url} to be a JDBC URL
 * ("jdbc:..."). Cloud providers (Railway, Render, Heroku, Supabase, Neon, ...)
 * commonly expose {@code DATABASE_URL} as a URL-style PostgreSQL connection
 * string instead, e.g.
 * {@code postgresql://user:pass@host:5432/dbname?sslmode=require}. Passing that
 * value through unchanged fails at startup with
 * {@code 'url' must start with "jdbc"}.</p>
 *
 * <p>
 * This post-processor accepts both forms without touching the database:
 * <ul>
 * <li>{@code jdbc:...} values are used as-is.</li>
 * <li>{@code postgres://} / {@code postgresql://} values are converted to
 * {@code jdbc:postgresql://host:port/dbname?params}. Credentials embedded in
 * the URL are supplied as {@code spring.datasource.username}/{@code password}
 * when those properties are not already set, and are removed from the JDBC
 * URL.</li>
 * <li>Other non-JDBC values are left untouched so the startup error remains
 * explicit.</li>
 * </ul>
 * The original environment variable is never modified and no secrets are
 * logged.</p>
 */
public class DatabaseUrlEnvironmentPostProcessor implements EnvironmentPostProcessor {

    /**
     * Property source name; lowest precedence so explicit properties always
     * win.
     */
    static final String SOURCE_NAME = "krikbuzzDatabaseUrlNormalization";

    private static final String JDBC_PREFIX = "jdbc:";
    private static final String POSTGRES_SCHEME = "postgres";
    private static final String POSTGRESQL_SCHEME = "postgresql";
    private static final String JDBC_POSTGRES_PREFIX = "jdbc:postgresql://";
    private static final int DEFAULT_POSTGRES_PORT = 5432;

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        String raw = firstNonBlank(environment.getProperty("DATABASE_URL"),
                environment.getProperty("spring.datasource.url"));
        if (raw == null) {
            return;
        }
        Normalized normalized = normalize(raw);
        if (normalized == null) {
            return;
        }
        Map<String, Object> overrides = new HashMap<>();
        overrides.put("spring.datasource.url", normalized.jdbcUrl);
        overrides.put("DATABASE_URL", normalized.jdbcUrl);
        // Only fill credentials that are missing; explicit DATABASE_USERNAME/PASSWORD win.
        if (normalized.username != null && isBlank(environment.getProperty("spring.datasource.username"))) {
            overrides.put("spring.datasource.username", normalized.username);
            overrides.put("DATABASE_USERNAME", normalized.username);
        }
        if (normalized.password != null && isBlank(environment.getProperty("spring.datasource.password"))) {
            overrides.put("spring.datasource.password", normalized.password);
            overrides.put("DATABASE_PASSWORD", normalized.password);
        }
        // Highest precedence: application.properties maps spring.datasource.url=${DATABASE_URL},
        // so the normalized value must override both keys (the raw env var is never modified).
        environment.getPropertySources().addFirst(new MapPropertySource(SOURCE_NAME, overrides));
    }

    /**
     * Converts a URL-style or JDBC PostgreSQL connection string into a JDBC URL
     * plus optional credentials. Returns {@code null} when the value is already
     * a usable JDBC URL or is not a recognized PostgreSQL URL (left untouched
     * on purpose).
     */
    static Normalized normalize(String rawUrl) {
        if (rawUrl == null) {
            return null;
        }
        String url = rawUrl.trim();
        if (url.isEmpty()) {
            return null;
        }
        if (url.regionMatches(true, 0, JDBC_PREFIX, 0, JDBC_PREFIX.length())) {
            return null; // Already a JDBC URL - nothing to do.
        }
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            return null;
        }
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase(POSTGRES_SCHEME) || scheme.equalsIgnoreCase(POSTGRESQL_SCHEME))) {
            return null;
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return null;
        }
        int port = uri.getPort() > 0 ? uri.getPort() : DEFAULT_POSTGRES_PORT;
        String jdbcUrl = JDBC_POSTGRES_PREFIX + host + ":" + port + sanitizePath(uri.getRawPath());
        if (uri.getRawQuery() != null && !uri.getRawQuery().isBlank()) {
            jdbcUrl += "?" + uri.getRawQuery();
        }

        String username = null;
        String password = null;
        String rawUserInfo = uri.getRawUserInfo();
        if (rawUserInfo != null && !rawUserInfo.isEmpty()) {
            int colon = rawUserInfo.indexOf(':');
            if (colon >= 0) {
                username = decode(rawUserInfo.substring(0, colon));
                password = decode(rawUserInfo.substring(colon + 1));
            } else {
                username = decode(rawUserInfo);
            }
        }
        return new Normalized(jdbcUrl, username, password);
    }

    private static String sanitizePath(String rawPath) {
        if (rawPath == null || rawPath.isBlank() || "/".equals(rawPath)) {
            return "";
        }
        return rawPath;
    }

    private static String decode(String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return value;
        }
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (!isBlank(value)) {
                return value;
            }
        }
        return null;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * Result of URL normalization. Credentials are never logged.
     */
    static final class Normalized {

        final String jdbcUrl;
        final String username;
        final String password;

        Normalized(String jdbcUrl, String username, String password) {
            this.jdbcUrl = jdbcUrl;
            this.username = username;
            this.password = password;
        }
    }
}
