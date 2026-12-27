package com.krikbuzz.cricket;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class RealMatchRegistry {

    private final JdbcTemplate jdbc;

    RealMatchRegistry(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void record(RealMatchDtos.Summary match, Instant syncedAt) {
        long id = Long.parseLong(match.id());
        OffsetDateTime timestamp = syncedAt.atOffset(ZoneOffset.UTC);
        if (advance(match.provider(), id, timestamp) != 0) {
            return;
        }
        try {
            jdbc.update("INSERT INTO real_cricket_matches (provider, provider_match_id, last_synced_at) VALUES (?, ?, ?)",
                    match.provider(), id, timestamp);
        } catch (DuplicateKeyException racedOrOlder) {
            advance(match.provider(), id, timestamp);
        }
    }

    private int advance(String provider, long id, OffsetDateTime timestamp) {
        return jdbc.update("""
                UPDATE real_cricket_matches SET last_synced_at = ?
                WHERE provider = ? AND provider_match_id = ? AND last_synced_at <= ?
                """, timestamp, provider, id, timestamp);
    }
}
