package com.krikbuzz.cricket;

import java.time.Instant;
import java.util.List;

public final class RealMatchDtos {

    private RealMatchDtos() {
    }

    public enum Mode {
        REAL_MATCH, SIMULATED_MATCH
    }

    public enum State {
        LIVE, UPCOMING, COMPLETED, UNKNOWN
    }

    public record Team(long id, String name, String code, String logo) {}

    public record Innings(long teamId, Integer number, Integer runs, Integer wickets, String overs) {}

    public record Summary(String id, Mode mode, String provider, Team home, Team away, Instant startsAt,
            String format, String status, State state, String note, List<Innings> innings) {}

    public record Batter(String name, Integer runs, Integer balls, Integer fours, Integer sixes) {}

    public record Bowler(String name, String overs, Integer runs, Integer wickets) {}

    public record Delivery(String ball, String bowler, String batter, String outcome, Integer runs, Boolean wicket) {}

    public record Details(Summary match, String venue, List<Batter> batting, List<Bowler> bowling,
            List<Delivery> deliveries) {}

    public record Snapshot<T>(T data, Instant syncedAt, boolean stale) {}

    public record ScoreEvent(String type, Snapshot<Summary> snapshot) {}

    public record Insight(String text, String source, Instant scoreSyncedAt) {}
}
