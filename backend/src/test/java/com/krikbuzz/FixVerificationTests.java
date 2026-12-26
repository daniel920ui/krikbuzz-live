package com.krikbuzz;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.dto.ApiDtos.PredictionRequest;
import com.krikbuzz.entity.Ball;
import com.krikbuzz.entity.Inning;
import com.krikbuzz.entity.Match;
import com.krikbuzz.entity.Role;
import com.krikbuzz.entity.User;
import com.krikbuzz.exception.ApiException;
import com.krikbuzz.repository.BallRepository;
import com.krikbuzz.repository.InningRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.repository.UserRepository;
import com.krikbuzz.service.PredictionService;
import com.krikbuzz.websocket.MatchWebSocketHandler;

@SpringBootTest(properties = {"SPORTMONKS_API_TOKEN=", "app.simulator.enabled=false"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FixVerificationTests {

    @Autowired
    MockMvc http;
    @Autowired
    MatchRepository matches;
    @Autowired
    InningRepository innings;
    @Autowired
    BallRepository balls;
    @Autowired
    UserRepository users;
    @Autowired
    PredictionService predictions;

    @BeforeEach
    @SuppressWarnings("unused")
    void seedDemo() {
        if (matches.findById("demo").isEmpty()) {
            var m = new Match();
            m.setId("demo");
            m.setTeamA("India");
            m.setTeamB("Australia");
            m.setStatus("LIVE");
            m.setCurrentInnings(1);
            matches.save(m);
            var i = new Inning();
            i.setMatch(m);
            i.setInningsNumber(1);
            i.setBattingTeam("India");
            innings.save(i);
        }
    }

    @Test
    void negativeSinceIsRejectedByReplayApi() throws Exception {
        http.perform(MockMvcRequestBuilders.get("/api/matches/demo/balls?since=-1"))
                .andExpect(MockMvcResultMatchers.status().isUnprocessableEntity())
                .andExpect(MockMvcResultMatchers.jsonPath("$.error").exists());
    }

    @Test
    void malformedJsonAndBadParametersReturnJsonErrors() throws Exception {
        http.perform(MockMvcRequestBuilders.post("/api/matches/demo/ask")
                .contentType("application/json").content("{not-json"))
                .andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.error").value("Invalid request"));
        http.perform(MockMvcRequestBuilders.get("/api/matches/demo/balls?since=abc"))
                .andExpect(MockMvcResultMatchers.status().isBadRequest())
                .andExpect(MockMvcResultMatchers.jsonPath("$.error").value("Invalid request"));
    }

    @Test
    void askUnknownMatchReturns404() throws Exception {
        http.perform(MockMvcRequestBuilders.post("/api/matches/missing/ask")
                .contentType("application/json").content("{\"question\":\"what is the score?\"}"))
                .andExpect(MockMvcResultMatchers.status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "FAN")
    void adminSimulationIsForbiddenForFans() throws Exception {
        http.perform(MockMvcRequestBuilders.get("/api/matches/demo/simulate"))
                .andExpect(MockMvcResultMatchers.status().isForbidden());
        http.perform(MockMvcRequestBuilders.post("/api/matches/demo/simulate"))
                .andExpect(MockMvcResultMatchers.status().isForbidden());
    }

    @Test
    void anonymousDiagnosticsAreRejected() throws Exception {
        http.perform(MockMvcRequestBuilders.get("/api/diagnostics/gemini"))
                .andExpect(MockMvcResultMatchers.status().isUnauthorized());
    }

    @Test
    void stadiumReplayIncludesLegalAndPlayerFields() {
        var match = matches.findById("demo").orElseThrow();
        var inning = innings.findByMatchIdAndInningsNumber("demo", 1).orElseThrow();
        var ball = new Ball();
        ball.setMatch(match);
        ball.setInning(inning);
        ball.setSeq(9001 + new Random().nextInt(100000));
        ball.setOverNumber(0);
        ball.setBallNumber(1);
        ball.setBatsman("S. Gill");
        ball.setBowler("M. Starc");
        ball.setBatsmanRuns(4);
        ball.setTotalRuns(4);
        ball.setWicket(false);
        ball.setLegal(true);
        ball.setAiCommentary("Four!");
        balls.saveAndFlush(ball);
        try {
            http.perform(MockMvcRequestBuilders.get("/api/matches/demo/balls?since=" + (ball.getSeq() - 1)))
                    .andExpect(MockMvcResultMatchers.status().isOk())
                    .andExpect(MockMvcResultMatchers.jsonPath("$.balls[0].legal").value(true))
                    .andExpect(MockMvcResultMatchers.jsonPath("$.balls[0].batsman").value("S. Gill"))
                    .andExpect(MockMvcResultMatchers.jsonPath("$.balls[0].bowler").value("M. Starc"));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    void predictionsRejectedWhenInningsIsNotLive() {
        var inning = innings.findByMatchIdAndInningsNumber("demo", 1).orElseThrow();
        var fan = new User();
        fan.setName("Predictor");
        fan.setEmail("prediction-" + System.nanoTime() + "@krikbuzz.test");
        fan.setPasswordHash("x");
        fan.setRole(Role.FAN);
        final User savedFan = users.save(fan);
        var previousStatus = inning.getStatus();
        inning.setStatus("COMPLETE");
        innings.saveAndFlush(inning);
        try {
            var currentOver = inning.getLegalBalls() / 6;
            var error = assertThrows(ApiException.class,
                    () -> predictions.submit("demo", new PredictionRequest(1, currentOver, "0-5"), savedFan));
            assertEquals(422, error.getStatus());
        } finally {
            inning.setStatus(previousStatus == null ? "LIVE" : previousStatus);
            innings.saveAndFlush(inning);
        }
    }

    @Test
    void websocketRejectsUnknownMatchAndNegativeSince() throws Exception {
        var handler = new MatchWebSocketHandler(balls, matches, new ObjectMapper());
        var unknown = new FakeSession("ws://localhost/ws?matchId=does-not-exist&since=0");
        handler.afterConnectionEstablished(unknown);
        assertTrue(unknown.closed, "Unknown match must be closed");
        assertEquals("1008", unknown.closeStatus);

        var negative = new FakeSession("ws://localhost/ws?matchId=demo&since=-5");
        handler.afterConnectionEstablished(negative);
        assertTrue(negative.closed, "Negative since must be closed");
        assertEquals("1007", negative.closeStatus);
    }

    @Test
    void websocketRemovesFailedSessionsDuringBroadcast() throws Exception {
        var handler = new MatchWebSocketHandler(balls, matches, new ObjectMapper());
        var healthy = new FakeSession("ws://localhost/ws?matchId=demo&since=999999999");
        handler.afterConnectionEstablished(healthy);
        var broken = new FakeSession("ws://localhost/ws?matchId=demo&since=999999999");
        broken.failOnSend = true;
        handler.afterConnectionEstablished(broken);
        assertFalse(healthy.closed);
        handler.broadcast("demo", new com.krikbuzz.dto.ApiDtos.BallDto(999999999, "demo", 1, 0, 1, 1, 0, "text", "FALLBACK", true, "A", "B", 1));
        assertTrue(broken.closed, "Failed session is closed and removed");
        assertEquals(1, healthy.messages.size());
        assertTrue(healthy.messages.get(0).contains("\"legal\":true"));
    }

    private static final class FakeSession implements org.springframework.web.socket.WebSocketSession {

        final List<String> messages = new ArrayList<>();
        final URI uri;
        boolean closed;
        boolean failOnSend;
        String closeStatus;

        FakeSession(String uri) {
            this.uri = URI.create(uri);
        }

        @Override
        public String getId() {
            return "fake";
        }

        @Override
        public org.springframework.http.HttpHeaders getHandshakeHeaders() {
            return new org.springframework.http.HttpHeaders();
        }

        @Override
        public Map<String, Object> getAttributes() {
            return new HashMap<>();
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
        public void setTextMessageSizeLimit(int v) {
        }

        @Override
        public int getTextMessageSizeLimit() {
            return 65536;
        }

        @Override
        public void setBinaryMessageSizeLimit(int v) {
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
            return !closed;
        }

        @Override
        public URI getUri() {
            return uri;
        }

        @Override
        public void sendMessage(org.springframework.web.socket.WebSocketMessage<?> message) throws java.io.IOException {
            if (failOnSend) {
                throw new java.io.IOException("broken");
            }
            messages.add((String) message.getPayload());
        }

        @Override
        public void close() {
            closed = true;
        }

        @Override
        public void close(org.springframework.web.socket.CloseStatus status) {
            closed = true;
            closeStatus = String.valueOf(status.getCode());
        }
    }
}
