package com.krikbuzz.cricket;

import static com.krikbuzz.cricket.RealMatchDtos.*;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.krikbuzz.exception.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Provider-backed store, isolated from demo fallback and simulation. */
@Service
public class RealMatches {
    private static final Logger log = LoggerFactory.getLogger(RealMatches.class);
    private final SportmonksClient client;
    private final RealMatchRegistry registry;
    private final RealMatchWebSocketHandler socket;
    private final Clock clock;
    private final Cache<String, Cached<?>> cache = Caffeine.newBuilder()
            .maximumSize(128).expireAfterWrite(Duration.ofMinutes(2)).build();
    private final Cache<String, Object> requestLocks = Caffeine.newBuilder().maximumSize(256).build();
    private final Cache<String, String> sentPayloads = Caffeine.newBuilder().maximumSize(256).build();
    private final List<Snapshot<Summary>> known = new ArrayList<>();
    private volatile Instant lastFixtureSync = Instant.MIN;
    private volatile Instant lastFixtureFailure = Instant.MIN;

    @Autowired
    public RealMatches(SportmonksClient client, RealMatchRegistry registry,
                       @org.springframework.context.annotation.Lazy RealMatchWebSocketHandler socket) {
        this(client, registry, socket, Clock.systemUTC());
    }

    RealMatches(SportmonksClient client, RealMatchRegistry registry, RealMatchWebSocketHandler socket, Clock clock) {
        this.client = client;
        this.registry = registry;
        this.socket = socket;
        this.clock = clock;
    }

    public List<Snapshot<Summary>> all() {
        if (!client.configured()) throw new ApiException(503, "Real cricket feed is not configured");
        try { syncFixtures(); }
        catch (ApiException error) {
            log.warn("Real cricket list refresh unavailable: status={}", error.getStatus());
            if (lastFixtureSync.equals(Instant.MIN)) throw error;
        }
        // Expose cached matches with their actual timestamp; do not replace a missing provider score.
        return snapshotList();
    }

    /** No demo fallback: unavailable provider propagates an explicit API error. */
    public Snapshot<Details> details(long id) {
        return cached("detail:" + id, Duration.ofSeconds(30), () -> {
            Details result = client.details(id);
            Instant syncedAt = clock.instant();
            accept(java.util.List.of(result.match()), syncedAt);
            return result;
        });
    }

    synchronized void accept(List<Summary> matches, Instant now) {
        var next = new LinkedHashMap<String, Snapshot<Summary>>();
        for (Snapshot<Summary> existing : known) next.put(existing.data().id(), existing);
        for (Summary match : matches) {
            long id = Long.parseLong(match.id());
            var current = next.get(match.id());
            if (current != null && !now.isAfter(current.syncedAt())) continue;
            registry.record(match, now);
            var snapshot = new Snapshot<>(match, now, false);
            next.put(match.id(), snapshot);
            String payload = match.toString();
            if (!java.util.Objects.equals(sentPayloads.getIfPresent(match.id()), payload)) {
                sentPayloads.put(match.id(), payload);
                socket.publish(id, snapshot);
            }
            cache.invalidate("detail:" + id);
        }
        known.clear();
        known.addAll(next.values());
        cache.put("list", new Cached<>(List.copyOf(next.values()), now));
    }

    Snapshot<Summary> snapshot(long id) {
        if (!client.configured()) throw new ApiException(503, "Real cricket feed is not configured");
        var found = snapshotList().stream().filter(snapshot -> snapshot.data().id().equals(Long.toString(id)))
                .findFirst();
        return found.orElseGet(() -> {
            Snapshot<Details> details = details(id);
            return new Snapshot<>(details.data().match(), details.syncedAt(), details.stale());
        });
    }

    @SuppressWarnings("unchecked")
    private List<Snapshot<Summary>> snapshotList() {
        Cached<List<Snapshot<Summary>>> cached = (Cached<List<Snapshot<Summary>>>) cache.getIfPresent("list");
        if (cached != null && cached.syncedAt().plusSeconds(60).isAfter(clock.instant())) return cached.value();
        synchronized (this) { return known.stream().map(snapshot -> new Snapshot<>(snapshot.data(), snapshot.syncedAt(), true)).toList(); }
    }

    @Scheduled(fixedDelayString = "${app.real-matches.live-refresh-ms:60000}",
            initialDelayString = "${app.real-matches.live-refresh-ms:60000}")
    public void refreshLive() {
        if (!client.configured()) return;
        try {
            accept(client.live(), clock.instant());
            if (lastFixtureSync.plus(Duration.ofMinutes(30)).isBefore(clock.instant())) syncFixtures();
        } catch (ApiException error) {
            log.warn("Real cricket scheduled refresh unavailable: status={}", error.getStatus());
        }
    }

    private void syncFixtures() {
        Instant now = clock.instant();
        if (lastFixtureSync.plus(Duration.ofMinutes(1)).isAfter(now)
                || lastFixtureFailure.plus(Duration.ofSeconds(30)).isAfter(now)) return;
        try { accept(client.fixtures(), now); lastFixtureSync = now; }
        catch (ApiException error) { lastFixtureFailure = now; throw error; }
    }

    private <T> Snapshot<T> cached(String key, Duration ttl, Supplier<T> loader) {
        @SuppressWarnings("unchecked")
        var current = (Cached<T>) cache.getIfPresent(key);
        if (current != null && current.syncedAt().plus(ttl).isAfter(clock.instant())) return current.snapshot();
        Object lock = requestLocks.get(key, ignored -> new Object());
        synchronized (lock) {
            @SuppressWarnings("unchecked")
            var latest = (Cached<T>) cache.getIfPresent(key);
            if (latest != null && latest.syncedAt().plus(ttl).isAfter(clock.instant())) return latest.snapshot();
            T value = loader.get();
            var entry = new Cached<>(value, clock.instant());
            cache.put(key, entry);
            return entry.snapshot();
        }
    }

    private record Cached<T>(T value, Instant syncedAt) {
        Snapshot<T> snapshot() { return new Snapshot<>(value, syncedAt, false); }
    }
}
