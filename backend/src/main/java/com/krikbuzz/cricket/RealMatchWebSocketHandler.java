package com.krikbuzz.cricket;

import static com.krikbuzz.cricket.RealMatchDtos.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;

import java.util.Map;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Provider snapshots only. This channel has no simulator broadcast entry point.
 */
@Component
public class RealMatchWebSocketHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(RealMatchWebSocketHandler.class);
    private final ObjectMapper mapper;
    private final Function<Long, Snapshot<Summary>> snapshots;
    private final Map<Long, java.util.Set<WebSocketSession>> subscriptions = new ConcurrentHashMap<>();
    private final Map<Long, String> sent = new ConcurrentHashMap<>();
    private final Object registrationLock = new Object();

    @org.springframework.beans.factory.annotation.Autowired
    public RealMatchWebSocketHandler(ObjectMapper mapper, RealMatches realMatches) {
        this.mapper = mapper;
        this.snapshots = id -> realMatches.snapshot(id);
    }

    RealMatchWebSocketHandler(ObjectMapper mapper, Function<Long, Snapshot<Summary>> snapshots) {
        this.mapper = mapper;
        this.snapshots = snapshots;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        long id;
        try {
            id = Long.parseLong(UriComponentsBuilder.fromUri(session.getUri()).build()
                    .getQueryParams().getFirst("matchId"));
            if (id <= 0) throw new NumberFormatException();
        } catch (RuntimeException invalidId) {
            send(session, Map.of("type", "error", "message", "Provide a numeric provider matchId"));
            session.close(CloseStatus.BAD_DATA);
            return;
        }
        try {
            Snapshot<Summary> latest = snapshots.apply(id);
            TextMessage initial = message(latest);
            synchronized (registrationLock) {
                subscribe(session, id);
                sent.put(id, initial.getPayload());
                session.sendMessage(initial);
            }
        } catch (RuntimeException unavailable) {
            send(session, Map.of("type", "error", "message", "Real cricket feed is unavailable"));
            session.close(CloseStatus.SERVER_ERROR);
        }
    }

    private void subscribe(WebSocketSession session, long id) {
        remove(session);
        subscriptions.computeIfAbsent(id, key -> ConcurrentHashMap.newKeySet()).add(session);
    }

    /**
     * Called only after a provider match has been mapped and recorded.
     */
    void publish(long id, Snapshot<Summary> snapshot) {
        String json;
        try {
            json = mapper.writeValueAsString(new ScoreEvent("score", snapshot));
        } catch (JsonProcessingException error) {
            return;
        }
        // The cache already coalesces live requests, but this also protects concurrent and subscription replay.
        if (json.equals(sent.put(id, json))) {
            return;
        }
        synchronized (registrationLock) {
            for (WebSocketSession session : subscriptions.getOrDefault(id, java.util.Set.of())) {
                sendText(session, json);
            }
        }
    }



    private TextMessage message(Snapshot<Summary> snapshot) throws JsonProcessingException {
        return new TextMessage(mapper.writeValueAsString(new ScoreEvent("score", snapshot)));
    }

    private void send(WebSocketSession session, Object event) {
        try {
            sendText(session, mapper.writeValueAsString(event));
        } catch (JsonProcessingException ignored) {
            /* no serializable event */ }
    }

    private void sendText(WebSocketSession session, String json) {
        if (!session.isOpen()) {
            remove(session);
            return;
        }
        try {
            synchronized (session) {
                session.sendMessage(new TextMessage(json));
            }
        } catch (IOException | RuntimeException error) {
            remove(session);
        }
    }

    private void remove(WebSocketSession session) {
        for (var entry : subscriptions.entrySet()) {
            entry.getValue().remove(session);
            if (entry.getValue().isEmpty()) subscriptions.remove(entry.getKey(), entry.getValue());
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        remove(session);
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        remove(session);
        log.debug("Real score socket transport disconnected");
    }
}
