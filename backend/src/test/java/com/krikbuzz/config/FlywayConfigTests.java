package com.krikbuzz.config;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class FlywayConfigTests {

    @Test
    void migrationRunsNormally() {
        var flyway = mock(Flyway.class);

        new FlywayConfig().flywayMigrationStrategy().migrate(flyway);

        verify(flyway, times(1)).migrate();
        verify(flyway, never()).repair();
    }

    @Test
    void checksumMismatchIsPropagatedWithoutRepair() {
        var flyway = mock(Flyway.class);

        when(flyway.migrate())
                .thenThrow(new FlywayException("Migration checksum mismatch"));

        assertThrows(
                FlywayException.class,
                () -> new FlywayConfig().flywayMigrationStrategy().migrate(flyway)
        );

        verify(flyway, times(1)).migrate();
        verify(flyway, never()).repair();
    }
}