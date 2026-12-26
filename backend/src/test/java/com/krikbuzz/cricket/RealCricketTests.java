package com.krikbuzz.cricket;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.cricket.RealMatchDtos.*;
import com.krikbuzz.exception.ApiException;
import com.krikbuzz.service.AiService;
import com.krikbuzz.service.SimulatorService;
import java.io.IOException;
import java.net.URI;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.socket.*;
import reactor.core.publisher.Mono;

class RealCricketTests {

    private static final String MATCH = """
            {"id":67365,"starting_at":"2026-06-25T10:00:00.000000Z","type":"Test/5day","live":true,
              "status":"1st Innings","note":"Day 1 - Session 2",
              "localteam":{"id":38,"name":"England","code":"ENG","image_path":"https://cdn.sportmonks.com/images/cricket/teams/6/38.png"},
              "visitorteam":{"id":42,"name":"New Zealand","code":"NZ"},
              "runs":[{"team_id":42,"inning":1,"score":135,"wickets":0,"overs":34.2}],
              "batting":[{"player_id":205,"score":65,"ball":98,"four_x":6,"six_x":0}],
              "bowling":[{"player_id":424,"overs":4.2,"runs":15,"wickets":1}],
              "lineup":[{"id":205,"fullname":"Tom Latham"},{"id":424,"fullname":"Jofra Archer"}],
              "venue":{"name":"Trent Bridge","city":"Nottingham"},
              "balls":[{"ball":34.2,"batsman_id":205,"bowler_id":424,
                         "score":{"name":"No Run","runs":0,"is_wicket":false}}]}
            """;
    private final SportmonksMapper mapper = new SportmonksMapper();
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();
    private final Instant now = Instant.parse("2026-06-25T14:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);

    @Test
    void mapsDocumentedFixtureScorecardAndDeliveries() throws Exception {
        Summary s = mapper.summary(json.readTree(MATCH));
        assertEquals("67365", s.id());
        assertEquals(Mode.REAL_MATCH, s.mode());
        assertEquals(State.LIVE, s.state());
        assertEquals("England", s.home().name());
        assertEquals(135, s.innings().getFirst().runs());
        assertEquals("34.2", s.innings().getFirst().overs());
        assertNull(s.away().logo());
        var d = mapper.details(json.readTree(MATCH));
        assertEquals("Tom Latham", d.batting().getFirst().name());
        assertEquals("Trent Bridge", d.venue());
        assertEquals("No Run", d.deliveries().getFirst().outcome());
        assertEquals("Jofra Archer", d.bowling().getFirst().name());
        for (var state : Map.of("NS", State.UPCOMING, "Finished", State.COMPLETED, "Int.", State.LIVE).entrySet()) {
            assertEquals(state.getValue(), mapper.summary(json.readTree(MATCH.replace("\"1st Innings\"", "\"" + state.getKey() + "\""))).state());
        }
    }

    @Test
    void rejectsMissingIdsAndUnknownShapes() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> mapper.summary(json.readTree(MATCH.replace("67365", "0"))));
        assertThrows(IllegalArgumentException.class, () -> mapper.summary(json.readTree("{\"id\":3,\"status\":\"NS\"}")));
        assertThrows(IllegalArgumentException.class, () -> mapper.details(json.readTree(MATCH.replace("\"batting\":[", "\"batting\":{}, \"x\":["))));
    }

    @Test
    void cachesResponsesAndCancelsConcurrentDuplicateProviderGets() {
        var client = mock(SportmonksClient.class);
        var registry = mock(RealMatchRegistry.class);
        var ws = new RealMatchWebSocketHandler(json, id -> null);
        var repo = new RealMatches(client, registry, ws, clock);
        var summary = mapper.summary(read(MATCH));
        when(client.configured()).thenReturn(true);
        when(client.fixtures()).thenReturn(List.of(summary));
        when(client.details(67365)).thenReturn(mapper.details(read(MATCH)));
        repo.all();
        repo.all();
        repo.details(67365);
        repo.details(67365); // Cache hit, including list refresh throttle.
        verify(client, times(1)).fixtures();
        verify(client, times(1)).details(67365);
        verify(registry, times(1)).record(any(), any());
    }

    @Test
    void recordsProviderIdentityOnlyOnceAndDoesNotConfuseWithDemo() {
        var summary = mapper.summary(read(MATCH));
        var registry = mock(RealMatchRegistry.class);
        var ws = new RealMatchWebSocketHandler(json, id -> null);
        var client = mock(SportmonksClient.class);
        when(client.configured()).thenReturn(true);
        when(client.fixtures()).thenReturn(List.of(summary));
        when(client.details(67365)).thenReturn(mapper.details(read(MATCH)));
        var repo = new RealMatches(client, registry, ws, clock);
        repo.all();
        repo.details(67365);
        repo.refreshLive();
        verify(registry, times(1)).record(any(), any());
        assertEquals("999", mapper.summary(read(MATCH.replace("67365", "999"))).id());
        ArgumentCaptor<Summary> recorded = ArgumentCaptor.forClass(Summary.class);
        verify(registry, times(1)).record(recorded.capture(), any());
        assertTrue(recorded.getAllValues().stream().allMatch(item -> item.id().equals("67365")));
    }

    @Test
    void providerFailuresAreDistinctFromEmptyLists() throws Exception {
        var calls = new int[] {0};
        var client = WebClient.builder().exchangeFunction(request -> {
            calls[0]++;
            return Mono.just(ClientResponse.create(HttpStatus.TOO_MANY_REQUESTS)
                    .headers(h -> h.add(HttpHeaders.RETRY_AFTER, "30")).body("rate limited").build());
        }).build();
        var api = new SportmonksClient(client, "test-not-a-real-token", clock);
        assertEquals(503, assertThrows(ApiException.class, api::live).getStatus());
        assertEquals(503, assertThrows(ApiException.class, api::live).getStatus(), "Cooldown does not retry 429");
        assertEquals(1, calls[0]);
        assertThrows(ApiException.class, api::live, "Rate limit blocks further provider calls");
        var later = Clock.offset(clock, Duration.ofSeconds(61));
        var malformed = new SportmonksClient(WebClient.builder().exchangeFunction(ignored ->
                Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .body("{\"data\":[]}").build())).build(), "test-not-a-real-token", later);
        assertEquals(502, assertThrows(ApiException.class, () -> malformed.details(67365)).getStatus(),
                "A mapped ID mismatch/invalid delivery payload is a provider error");
    }

    @Test
    void simulatorModeRemainsBlockedForRealMatchIds() {
        var sim = mock(SimulatorService.class);
        var adminService = new com.krikbuzz.controller.AdminController(sim);
        assertEquals("unsupported", adminService.simulate("67365").get("status"));
        assertEquals("unsupported", adminService.start("67365").get("status"));
        assertEquals("unsupported", adminService.stop("67365").get("status"));
        verifyNoInteractions(sim);
    }

    @Test
    void broadcastsOnlyChangedProviderSnapshotsAndSendsReconnectSnapshot() throws Exception {
        var session = new FakeSocket();
        var fixture = mapper.summary(read(MATCH));
        var handler = new RealMatchWebSocketHandler(json, id -> new Snapshot<>(fixture, now, false));
        try (session) {
            handler.afterConnectionEstablished(session);
            assertEquals(1, session.messages.size(), "Reconnect returns latest provider snapshot");
            var message = json.readTree(session.messages.getFirst());
            assertEquals("score", message.path("type").asText());
            assertEquals("67365", message.path("snapshot").path("data").path("id").asText());
            handler.publish(67365, new Snapshot<>(fixture, now, false));
            assertEquals(1, session.messages.size(), "Same snapshot is not pushed twice");
            var changed = mapper.summary(read(MATCH.replace("1st Innings", "Finished")));
            handler.publish(67365, new Snapshot<>(changed, now.plusSeconds(1), false));
            assertEquals(2, session.messages.size());
            handler.afterConnectionClosed(session, CloseStatus.NORMAL);
            handler.publish(67365, new Snapshot<>(fixture, now.plusSeconds(2), false));
            assertEquals(2, session.messages.size(), "Closed connection is unsubscribed");
        }
    }

    @Test
    void providerDoesNotModifyScoreWhenInsightFails() throws Exception {
        var ai = mock(AiService.class);
        var details = mapper.details(read(MATCH));
        String before = details.match().toString();
        when(ai.generateRealMatchInsight(anyString())).thenReturn(null);
        var insight = new RealMatchInsightService(ai).explain(new Snapshot<>(details, now, false));
        assertEquals("PROVIDER_FACTS_ONLY", insight.source());
        assertEquals(before, details.match().toString());
        assertTrue(insight.text().contains("135"));
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(ai).generateRealMatchInsight(prompt.capture());
        assertTrue(prompt.getValue().contains("Do not add, predict or recalculate any scores"));
    }

    private com.fasterxml.jackson.databind.JsonNode read(String value) {
        try {
            return json.readTree(value);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private static final class FakeSocket implements WebSocketSession {

        final List<String> messages = new ArrayList<>();
        private final Map<String, Object> attrs = new HashMap<>();

        @Override
        public String getId() {
            return "test";
        }

        @Override
        public org.springframework.http.HttpHeaders getHandshakeHeaders() {
            return new org.springframework.http.HttpHeaders();
        }

        @Override
        public Map<String, Object> getAttributes() {
            return attrs;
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
        public void setTextMessageSizeLimit(int bytes) {
        }

        @Override
        public int getTextMessageSizeLimit() {
            return 65536;
        }

        @Override
        public void setBinaryMessageSizeLimit(int bytes) {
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
        public URI getUri() {
            return URI.create("ws://localhost/ws/cricket?matchId=67365");
        }

        @Override
        public void sendMessage(WebSocketMessage<?> message) {
            messages.add((String) message.getPayload());
        }

        @Override
        public void close() {
        }

        @Override
        public void close(CloseStatus status) {
        }
    }
}
