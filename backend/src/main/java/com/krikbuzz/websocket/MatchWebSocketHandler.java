package com.krikbuzz.websocket;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.dto.ApiDtos.BallDto;
import com.krikbuzz.repository.BallRepository;
import com.krikbuzz.repository.MatchRepository;

@Component
public class MatchWebSocketHandler extends TextWebSocketHandler {

    private final BallRepository balls;
    private final MatchRepository matches;
    private final ObjectMapper mapper;
    private final Map<String, Set<WebSocketSession>> sessions = new ConcurrentHashMap<>();
    private final Object broadcastLock = new Object();

    public MatchWebSocketHandler(BallRepository balls, MatchRepository matches, ObjectMapper mapper) {
        this.balls = balls;
        this.matches = matches;
        this.mapper = mapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        var uri = session.getUri();
        var params = parse(uri == null || uri.getQuery() == null ? "" : uri.getQuery());
        String matchId = params.getOrDefault("matchId", "demo");
        int since = 0;
        try {
            since = Integer.parseInt(params.getOrDefault("since", "0"));
        } catch (NumberFormatException ignored) {
        }
        if (since < 0 || matches.findById(matchId).isEmpty()) {
            try {
                session.sendMessage(new TextMessage(mapper.writeValueAsString(
                        Map.of("type", "error", "message", since < 0 ? "since must be zero or greater" : "Match not found"))));
            } catch (IOException ignored) {
            }
            session.close(since < 0 ? CloseStatus.BAD_DATA : CloseStatus.POLICY_VIOLATION);
            return;
        }
        synchronized (broadcastLock) {
            for (var ball : balls.replayByMatchAndSequence(matchId, since)) {
                var dto = new BallDto(ball.getSeq(), matchId, ball.getInning().getInningsNumber(), ball.getOverNumber(),
                        ball.getBallNumber(), ball.getTotalRuns(), ball.getWicket() ? 1 : 0, ball.getAiCommentary(),
                        Boolean.TRUE.equals(ball.getAiGenerated()) ? "GEMINI" : "FALLBACK",
                        Boolean.TRUE.equals(ball.getLegal()), ball.getBatsman(), ball.getBowler(), ball.getBatsmanRuns());
                if (!send(session, payload(dto))) {
                    removeSession(matchId, session);
                    return;
                }
            }
            sessions.computeIfAbsent(matchId, k -> ConcurrentHashMap.newKeySet()).add(session);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        for (var entry : sessions.entrySet()) {
            entry.getValue().remove(session);
            if (entry.getValue().isEmpty()) {
                sessions.remove(entry.getKey(), entry.getValue());
            }
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        closeAndRemove(session);
    }

    public void broadcast(String matchId, BallDto dto) {
        synchronized (broadcastLock) {
            String payload;
            try {
                payload = payload(dto);
            } catch (IOException e) {
                return;
            }
            for (var session : sessions.getOrDefault(matchId, Set.of())) {
                if (!send(session, payload)) {
                    closeAndRemove(session);
                }
            }
        }
    }

    public void broadcastObject(String matchId, Object payload) {
        synchronized (broadcastLock) {
            String json;
            try {
                json = mapper.writeValueAsString(payload);
            } catch (IOException e) {
                return;
            }
            for (var session : sessions.getOrDefault(matchId, Set.of())) {
                if (!send(session, json)) {
                    closeAndRemove(session);
                }
            }
        }
    }

    private String payload(BallDto dto) throws IOException {
        var body = new java.util.LinkedHashMap<String, Object>();
        body.put("type", "ball");
        body.put("seq", dto.seq());
        body.put("matchId", dto.matchId());
        body.put("innings", dto.innings());
        body.put("over", dto.over());
        body.put("ball", dto.ball());
        body.put("runs", dto.runs());
        body.put("wickets", dto.wickets());
        body.put("commentary", dto.commentary());
        body.put("commentarySource", dto.commentarySource());
        body.put("legal", dto.legal());
        body.put("batsman", dto.batsman());
        body.put("bowler", dto.bowler());
        body.put("batsmanRuns", dto.batsmanRuns());
        return mapper.writeValueAsString(body);
    }

    private boolean send(WebSocketSession session, String payload) {
        if (!session.isOpen()) {
            return false;
        }
        try {
            session.sendMessage(new TextMessage(payload));
            return true;
        } catch (IOException | RuntimeException error) {
            return false;
        }
    }

    private void closeAndRemove(WebSocketSession session) {
        for (var entry : sessions.entrySet()) {
            entry.getValue().remove(session);
            if (entry.getValue().isEmpty()) {
                sessions.remove(entry.getKey(), entry.getValue());
            }
        }
        try {
            session.close(CloseStatus.SESSION_NOT_RELIABLE);
        } catch (IOException | RuntimeException ignored) {
        }
    }

    private void removeSession(String matchId, WebSocketSession session) {
        var set = sessions.get(matchId);
        if (set != null) {
            set.remove(session);
            if (set.isEmpty()) {
                sessions.remove(matchId, set);
            }
        }
    }

    private Map<String, String> parse(String query) {
        var out = new HashMap<String, String>();
        for (String part : query.split("&")) {
            var kv = part.split("=", 2);
            if (kv.length == 2) {
                out.put(kv[0], java.net.URLDecoder.decode(kv[1], java.nio.charset.StandardCharsets.UTF_8));
            }
        }
        return out;
    }
}
