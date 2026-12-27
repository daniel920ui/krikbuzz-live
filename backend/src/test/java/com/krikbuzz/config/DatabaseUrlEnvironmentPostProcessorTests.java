package com.krikbuzz.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class DatabaseUrlEnvironmentPostProcessorTests {

    @Test
    void urlStylePostgresqlConnectionStringIsConvertedToJdbcUrl() {
        var result = DatabaseUrlEnvironmentPostProcessor.normalize(
                "postgresql://postgres:secret@db.example.com:6543/krikbuzz?sslmode=require");

        assertEquals("jdbc:postgresql://db.example.com:6543/krikbuzz?sslmode=require", result.jdbcUrl);
        assertEquals("postgres", result.username);
        assertEquals("secret", result.password);
    }

    @Test
    void postgresSchemeAndDefaultPortAreSupported() {
        var result = DatabaseUrlEnvironmentPostProcessor.normalize("postgres://user@localhost/krikbuzz_dev");

        assertEquals("jdbc:postgresql://localhost:5432/krikbuzz_dev", result.jdbcUrl);
        assertEquals("user", result.username);
        assertNull(result.password);
    }

    @Test
    void percentEncodedCredentialsAreDecoded() {
        var result = DatabaseUrlEnvironmentPostProcessor.normalize(
                "postgresql://user%40org:p%40ss%3Aword@host:5432/db");

        assertEquals("user@org", result.username);
        assertEquals("p@ss:word", result.password);
    }

    @Test
    void existingJdbcUrlIsLeftUntouched() {
        assertNull(DatabaseUrlEnvironmentPostProcessor.normalize(
                "jdbc:postgresql://localhost:5432/krikbuzz"));
        assertNull(DatabaseUrlEnvironmentPostProcessor.normalize(
                "jdbc:h2:file:./data/krikbuzz;MODE=PostgreSQL"));
    }

    @Test
    void nonPostgresValuesAreLeftUntouchedSoStartupErrorIsExplicit() {
        assertNull(DatabaseUrlEnvironmentPostProcessor.normalize("mysql://host/db"));
        assertNull(DatabaseUrlEnvironmentPostProcessor.normalize("not a url"));
        assertNull(DatabaseUrlEnvironmentPostProcessor.normalize(""));
        assertNull(DatabaseUrlEnvironmentPostProcessor.normalize(null));
    }
}
