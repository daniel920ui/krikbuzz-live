package com.krikbuzz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketExtension;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.dto.ApiDtos.BallDto;
import com.krikbuzz.entity.Ball;
import com.krikbuzz.entity.Inning;
import com.krikbuzz.entity.Match;
import com.krikbuzz.repository.BallRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.websocket.MatchWebSocketHandler;

/**
 * Repeatable in-process 50-client WebSocket broadcast, latency, ordering and replay harness.
 */
class Phase5WebSocketLoadTest {

    @Test
    void fiftyConcurrentClientsReceiveOrderedUniqueBallsUnderOneSecondWithReplay() throws Exception {
        var mapper = new ObjectMapper();
        var matchRepo = mock(MatchRepository.class);
        var ballRepo = mock(BallRepository.class);
        when(matchRepo.findById("demo")).thenReturn(Optional.of(new Match()));
        when(ballRepo.replayByMatchAndSequence("demo", 0)).thenReturn(List.of());

        var handler = new MatchWebSocketHandler(ballRepo, matchRepo, mapper);
        int clientCount = 50;
        int ballCount = 20;

        var clients = new ArrayList<TimedSession>();
        for (int i = 0; i < clientCount; i++) {
            var session = new TimedSession("client-" + i, "ws://localhost/ws?matchId=demo&since=0");
            handler.afterConnectionEstablished(session);
            clients.add(session);
        }

        var latenciesNanos = new ArrayList<Long>();
        for (int seq = 1; seq <= ballCount; seq++) {
            long start = System.nanoTime();
            handler.broadcast("demo", new BallDto(seq, "demo", 1, (seq - 1) / 6, ((seq - 1) % 6) + 1,
                    1, 0, "Single taken.", "FALLBACK", true, "R. Sharma", "P. Cummins", 1));
            for (var c : clients) {
                long received = c.receivedAt.get(seq - 1);
                latenciesNanos.add(received - start);
            }
        }

        for (var c : clients) {
            assertEquals(ballCount, c.payloads.size(), "Client " + c.id + " missed deliveries");
            var seen = new HashSet<Integer>();
            int prev = 0;
            for (String json : c.payloads) {
                var node = mapper.readTree(json);
                assertEquals("ball", node.path("type").asText());
                int seq = node.path("seq").asInt();
                assertTrue(seen.add(seq), "Duplicate seq " + seq);
                assertTrue(seq > prev, "Out-of-order seq " + seq + " after " + prev);
                prev = seq;
            }
        }

        Collections.sort(latenciesNanos);
        double avgMs = latenciesNanos.stream().mapToLong(Long::longValue).average().orElse(0) / 1_000_000.0;
        double p95Ms = latenciesNanos.get((int) Math.floor(latenciesNanos.size() * 0.95)) / 1_000_000.0;
        double maxMs = latenciesNanos.getLast() / 1_000_000.0;
        System.out.printf("WS_LOAD_METRICS clients=%d balls=%d samples=%d avgMs=%.3f p95Ms=%.3f maxMs=%.3f%n",
                clientCount, ballCount, latenciesNanos.size(), avgMs, p95Ms, maxMs);
        assertTrue(maxMs < 1000.0, "Max broadcast latency exceeded 1s: " + maxMs + "ms");

        // Reconnect & replay verification (since=15 must replay strictly 16..20 in order).
        var replayList = new ArrayList<Ball>();
        var inn = new Inning();
        inn.setInningsNumber(1);
        for (int seq = 16; seq <= 20; seq++) {
            var b = new Ball();
            b.setSeq(seq);
            b.setInning(inn);
            b.setOverNumber(2);
            b.setBallNumber(seq - 15);
            b.setTotalRuns(1);
            b.setWicket(false);
            b.setLegal(true);
            b.setAiCommentary("Replay " + seq);
            b.setAiGenerated(false);
            b.setBatsman("R. Sharma");
            b.setBowler("P. Cummins");
            b.setBatsmanRuns(1);
            replayList.add(b);
        }
        when(ballRepo.replayByMatchAndSequence("demo", 15)).thenReturn(replayList);
        var reconnected = new TimedSession("reconnected", "ws://localhost/ws?matchId=demo&since=15");
        handler.afterConnectionEstablished(reconnected);
        assertEquals(5, reconnected.payloads.size());
        for (int i = 0; i < 5; i++) {
            assertEquals(16 + i, mapper.readTree(reconnected.payloads.get(i)).path("seq").asInt());
        }
    }

    private static final class TimedSession implements WebSocketSession {
        final String id;
        final URI uri;
        final List<String> payloads = new CopyOnWriteArrayList<>();
        final List<Long> receivedAt = new CopyOnWriteArrayList<>();
        volatile boolean open = true;

        TimedSession(String id, String uri) {
            this.id = id;
            this.uri = URI.create(uri);
        }

        @Override public String getId() { return id; }
        @Override public HttpHeaders getHandshakeHeaders() { return new HttpHeaders(); }
        @Override public Map<String, Object> getAttributes() { return new HashMap<>(); }
        @Override public java.security.Principal getPrincipal() { return null; }
        @Override public java.net.InetSocketAddress getLocalAddress() { return null; }
        @Override public java.net.InetSocketAddress getRemoteAddress() { return null; }
        @Override public String getAcceptedProtocol() { return null; }
        @Override public void setTextMessageSizeLimit(int v) {}
        @Override public int getTextMessageSizeLimit() { return 65536; }
        @Override public void setBinaryMessageSizeLimit(int v) {}
        @Override public int getBinaryMessageSizeLimit() { return 65536; }
        @Override public List<WebSocketExtension> getExtensions() { return List.of(); }
        @Override public boolean isOpen() { return open; }
        @Override public URI getUri() { return uri; }
        @Override public void sendMessage(WebSocketMessage<?> message) {
            payloads.add((String) message.getPayload());
            receivedAt.add(System.nanoTime());
        }
        @Override public void close() { open = false; }
        @Override public void close(CloseStatus status) { open = false; }
    }
}
