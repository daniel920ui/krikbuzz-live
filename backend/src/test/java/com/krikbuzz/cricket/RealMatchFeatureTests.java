package com.krikbuzz.cricket;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.cricket.RealMatchDtos.*;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Exercises the real provider data path against disposable H2, with no external
 * requests.
 */
@SpringBootTest(properties = "SPORTMONKS_API_TOKEN=")
@ActiveProfiles("test")
class RealMatchFeatureTests {

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    RealMatches service;
    @Autowired
    RealMatches realMatchesComponent;
    @Autowired
    ObjectMapper mapper;
    private final RealMatchRegistry registry;
    private final Clock now = Clock.fixed(Instant.parse("2026-06-25T14:00:00Z"), ZoneOffset.UTC);

    RealMatchFeatureTests(@Autowired JdbcTemplate jdbc) {
        this.registry = new RealMatchRegistry(jdbc);
    }

    @Test
    void flywayCreatesRealMatchTableIndependentOfDemo() {
        assertEquals(1, jdbc.queryForObject("""
                SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE LOWER(TABLE_NAME) = 'real_cricket_matches'
                """, Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM matches WHERE id <> 'demo'", Integer.class));
    }

    @Test
    void registryPreventsDuplicatesAndDoesNotOverwriteNewerSync() {
        var match = summary();
        registry.record(match, now.instant());
        registry.record(match, now.instant().minusSeconds(30));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM real_cricket_matches WHERE provider='SPORTMONKS' AND provider_match_id=67365", Integer.class));
        assertEquals(now.instant(), jdbc.queryForObject("SELECT last_synced_at FROM real_cricket_matches WHERE provider_match_id=67365", java.time.OffsetDateTime.class).toInstant());
        registry.record(match, now.instant().plusSeconds(30));
        assertEquals(now.instant().plusSeconds(30), jdbc.queryForObject("SELECT last_synced_at FROM real_cricket_matches WHERE provider_match_id=67365", java.time.OffsetDateTime.class).toInstant());
    }

    @Test
    void webSocketBroadcastsDeduplicatesAndReplaysLatestSnapshot() throws Exception {
        var session = new Session();
        var handler = new RealMatchWebSocketHandler(mapper, id -> new Snapshot<>(summary(), now.instant(), false));
        handler.afterConnectionEstablished(session);
        assertEquals(1, session.messages.size());
        assertEquals("REAL_MATCH", mapper.readTree(session.messages.getFirst()).path("snapshot").path("data").path("mode").asText());
        handler.publish(67365, new Snapshot<>(summary(), now.instant(), false));
        assertEquals(1, session.messages.size(), "A repeated provider snapshot must not wake the client twice");
        var finished = new Summary("67365", Mode.REAL_MATCH, "SPORTMONKS", summary().home(), summary().away(), now.instant(), "T20", "Finished", State.COMPLETED, "Complete", List.of());
        handler.publish(67365, new Snapshot<>(finished, now.instant().plusSeconds(1), false));
        assertEquals(2, session.messages.size());
        assertEquals("COMPLETED", mapper.readTree(session.messages.get(1)).path("snapshot").path("data").path("state").asText());
        handler.afterConnectionClosed(session, null);
    }

    @Test
    void concurrentSameMatchProviderRequestsShareACacheFill() throws Exception {
        var calls = new AtomicInteger();
        CountDownLatch started = new CountDownLatch(1);
        var fixture = summary();
        var details = new Details(fixture, "Trent Bridge", List.of(), List.of(), List.of());
        var client = mock(SportmonksClient.class);
        when(client.configured()).thenReturn(true);
        when(client.fixtures()).thenReturn(List.of(fixture));
        when(client.details(anyLong())).thenAnswer(invocation -> {
            calls.incrementAndGet();
            started.countDown();
            Thread.sleep(100);
            long id = invocation.getArgument(0);
            return new Details(new Summary(Long.toString(id), Mode.REAL_MATCH, "SPORTMONKS", fixture.home(),
                    fixture.away(), fixture.startsAt(), fixture.format(), fixture.status(), fixture.state(),
                    fixture.note(), fixture.innings()), details.venue(), details.batting(), details.bowling(), details.deliveries());
        });
        var registryMock = mock(RealMatchRegistry.class);
        var handler = new RealMatchWebSocketHandler(mapper, id -> new Snapshot<>(fixture, now.instant(), false));
        var matches = new RealMatches(client, registryMock, handler, now);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> matches.details(67365));
            assertTrue(started.await(1, TimeUnit.SECONDS));
            var second = pool.submit(() -> matches.details(67365));
            assertEquals(first.get(5, TimeUnit.SECONDS).data().venue(), second.get(5, TimeUnit.SECONDS).data().venue());
            assertEquals(1, calls.get());
        }
        try {
            var concurrent = Executors.newFixedThreadPool(12);
            try (concurrent) {
                var tasks = new java.util.ArrayList<java.util.concurrent.Future<Snapshot<Details>>>();
                for (int i = 0; i < 12; i++) tasks.add(concurrent.submit(() -> matches.details(67366)));
                for (var task : tasks) {
                    assertEquals("Trent Bridge", task.get(5, TimeUnit.SECONDS).data().venue());
                    assertEquals("67366", task.get().data().match().id());
                }
            }
        } catch (Exception e) { fail(e); }
        assertEquals(2, calls.get());
    }

    @Test
    void demoIdNeverResolvesThroughRealProvider() {
        var client = new SportmonksClient(org.springframework.web.reactive.function.client.WebClient.builder().build(),
                "", now);
        var matches = new RealMatches(client, mock(RealMatchRegistry.class), new RealMatchWebSocketHandler(mapper, id -> null), now);
        assertEquals(503, assertThrows(com.krikbuzz.exception.ApiException.class, () -> matches.details(1)).getStatus());
    }

    private Summary summary() {
        try {
            var node = mapper.readTree("""
                    {"id":67365,"starting_at":"2026-06-25T10:00:00.000000Z","type":"T20","live":true,"status":"1st Innings",
                     "localteam":{"id":38,"name":"England","code":"ENG"},"visitorteam":{"id":42,"name":"New Zealand","code":"NZ"},
                     "runs":[{"team_id":42,"inning":1,"score":135,"wickets":2,"overs":34.2}]}
                    """);
            return new SportmonksMapper().summary(node);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static final class Session implements org.springframework.web.socket.WebSocketSession {

        final List<String> messages = new CopyOnWriteArrayList<>();

        @Override
        public String getId() {
            return "test-session";
        }

        @Override
        public org.springframework.http.HttpHeaders getHandshakeHeaders() {
            return new org.springframework.http.HttpHeaders();
        }

        @Override
        public Map<String, Object> getAttributes() {
            return Map.of();
        }

        @Override
        public java.security.Principal getPrincipal() {
            return null;
        }

        @Override
        public java.net.InetSocketAddress getLocalAddress() {
            return null;
        }

        @Override
        public java.net.InetSocketAddress getRemoteAddress() {
            return null;
        }

        @Override
        public String getAcceptedProtocol() {
            return null;
        }

        @Override
        public void setTextMessageSizeLimit(int value) {
        }

        @Override
        public int getTextMessageSizeLimit() {
            return 65536;
        }

        @Override
        public void setBinaryMessageSizeLimit(int value) {
        }

        @Override
        public int getBinaryMessageSizeLimit() {
            return 65536;
        }

        @Override
        public List<org.springframework.web.socket.WebSocketExtension> getExtensions() {
            return List.of();
        }

        @Override
        public boolean isOpen() {
            return true;
        }

        @Override
        public java.net.URI getUri() {
            return java.net.URI.create("ws://localhost/ws/cricket?matchId=67365");
        }

        @Override
        public void sendMessage(org.springframework.web.socket.WebSocketMessage<?> message) {
            messages.add((String) message.getPayload());
        }

        @Override
        public void close() {
        }

        @Override
        public void close(org.springframework.web.socket.CloseStatus status) {
        }
    }
}
