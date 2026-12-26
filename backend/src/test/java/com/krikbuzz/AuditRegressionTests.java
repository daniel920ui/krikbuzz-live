package com.krikbuzz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.krikbuzz.dto.ApiDtos.PredictionRequest;
import com.krikbuzz.entity.Ball;
import com.krikbuzz.entity.ChatMessage;
import com.krikbuzz.entity.Inning;
import com.krikbuzz.entity.Match;
import com.krikbuzz.entity.Prediction;
import com.krikbuzz.entity.PredictionScore;
import com.krikbuzz.entity.Role;
import com.krikbuzz.entity.User;
import com.krikbuzz.exception.ApiException;
import com.krikbuzz.repository.BallRepository;
import com.krikbuzz.repository.ChatMessageRepository;
import com.krikbuzz.repository.InningRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.repository.PredictionRepository;
import com.krikbuzz.repository.PredictionScoreRepository;
import com.krikbuzz.service.AiService;
import com.krikbuzz.service.AiService.ModerationResult;
import com.krikbuzz.service.ChatService;
import com.krikbuzz.service.PredictionService;
import com.krikbuzz.websocket.MatchWebSocketHandler;

class AuditRegressionTests {

    @Test
    void predictionLocksOnceOverHasStartedAndAllowsNextOver() {
        var predictions = mock(PredictionRepository.class);
        var scores = mock(PredictionScoreRepository.class);
        var matches = mock(MatchRepository.class);
        var innings = mock(InningRepository.class);
        var balls = mock(BallRepository.class);
        var service = new PredictionService(predictions, scores, matches, innings, balls);

        var match = new Match();
        match.setId("demo");
        match.setStatus("LIVE");
        var inning = new Inning();
        inning.setMatch(match);
        inning.setInningsNumber(1);
        inning.setLegalBalls(8); // Over 1 (0-indexed) is in progress (1.2 overs)
        inning.setStatus("LIVE");
        var fan = new User();
        fan.setId(UUID.randomUUID());
        fan.setRole(Role.FAN);

        when(matches.findById("demo")).thenReturn(Optional.of(match));
        when(innings.findByMatchIdAndInningsNumber("demo", 1)).thenReturn(Optional.of(inning));
        when(predictions.findByUserIdAndMatchIdAndInningsAndOverNumber(fan.getId(), "demo", 1, 2))
                .thenReturn(Optional.empty());
        when(predictions.save(org.mockito.ArgumentMatchers.any(Prediction.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        var locked = assertThrows(ApiException.class,
                () -> service.submit("demo", new PredictionRequest(1, 1, "6-10"), fan));
        assertEquals(422, locked.getStatus());

        var saved = service.submit("demo", new PredictionRequest(1, 2, "6-10"), fan);
        assertEquals(2, saved.getOverNumber());
        assertEquals("6-10", saved.getBucket());
    }

    @Test
    void scoreOverUsesOnlyLatestContiguousSequenceBlock() {
        var predictions = mock(PredictionRepository.class);
        var scores = mock(PredictionScoreRepository.class);
        var matches = mock(MatchRepository.class);
        var innings = mock(InningRepository.class);
        var balls = mock(BallRepository.class);
        var service = new PredictionService(predictions, scores, matches, innings, balls);

        var match = new Match();
        match.setId("demo");
        // Previous cycle had 14 runs at seq 1..2; current cycle has 4 runs at seq 250..251.
        var old1 = ball(1, 6);
        var old2 = ball(2, 8);
        var cur1 = ball(250, 1);
        var cur2 = ball(251, 3);

        var fan = new User();
        fan.setId(UUID.randomUUID());
        var exact = new Prediction();
        exact.setUser(fan);
        exact.setMatch(match);
        exact.setInnings(1);
        exact.setOverNumber(0);
        exact.setBucket("0-5");
        exact.setScored(false);

        when(balls.findByMatchIdAndInningInningsNumberAndOverNumberOrderBySeqAsc("demo", 1, 0))
                .thenReturn(List.of(old1, old2, cur1, cur2));
        when(predictions.findByMatchIdAndInningsAndOverNumber("demo", 1, 0))
                .thenReturn(List.of(exact));
        when(scores.findByUserIdAndMatchId(fan.getId(), "demo"))
                .thenReturn(Optional.of(new PredictionScore()));

        service.scoreOver("demo", 1, 0);

        assertEquals(10, exact.getPoints());
        assertTrue(exact.getScored());
    }

    @Test
    void askAnswersShortScoreQueriesAndRefusesUnsupportedOnes() {
        var balls = mock(BallRepository.class);
        var innings = mock(InningRepository.class);
        var matches = mock(MatchRepository.class);
        var socket = mock(MatchWebSocketHandler.class);
        var ai = new AiService("", "gemini-2.0-flash", balls, innings, matches, socket);

        var match = new Match();
        match.setId("demo");
        match.setCurrentInnings(1);
        var inning = new Inning();
        inning.setMatch(match);
        inning.setInningsNumber(1);
        inning.setTotalRuns(84);
        inning.setWickets(3);
        inning.setLegalBalls(60);

        when(matches.findById("demo")).thenReturn(Optional.of(match));
        when(innings.findByMatchIdAndInningsNumber("demo", 1)).thenReturn(Optional.of(inning));
        when(balls.findByMatchIdAndInningInningsNumberOrderBySeqAsc("demo", 1)).thenReturn(List.of());

        assertTrue(ai.ask("demo", "score?").contains("84 runs"));
        assertTrue(ai.ask("demo", "what's the score?").contains("3 wickets"));
        assertTrue(ai.ask("demo", "Who will win tomorrow?").contains("only answer questions"));
    }

    @Test
    void chatEnforcesRateLimitBeforeCallingAiModeration() {
        var messages = mock(ChatMessageRepository.class);
        var matches = mock(MatchRepository.class);
        var socket = mock(MatchWebSocketHandler.class);
        var ai = mock(AiService.class);
        var chat = new ChatService(messages, matches, socket, ai);

        var match = new Match();
        match.setId("demo");
        var user = new User();
        user.setId(UUID.randomUUID());
        user.setName("Fan");

        when(matches.findById("demo")).thenReturn(Optional.of(match));
        when(ai.moderate(anyString())).thenReturn(new ModerationResult(true, "GEMINI"));
        when(messages.save(org.mockito.ArgumentMatchers.any(ChatMessage.class))).thenAnswer(inv -> {
            ChatMessage m = inv.getArgument(0);
            m.setId(UUID.randomUUID());
            return m;
        });

        for (int i = 0; i < 5; i++) {
            chat.post("demo", "Great shot " + i, user);
        }
        var limited = assertThrows(ApiException.class, () -> chat.post("demo", "One too many", user));
        assertEquals(429, limited.getStatus());
        verify(ai, times(5)).moderate(anyString());
        verify(messages, times(5)).save(org.mockito.ArgumentMatchers.any(ChatMessage.class));
    }

    @Test
    void chatRejectsBlockedMessageWith422AndSkipsAi() {
        var messages = mock(ChatMessageRepository.class);
        var matches = mock(MatchRepository.class);
        var socket = mock(MatchWebSocketHandler.class);
        var ai = mock(AiService.class);
        var chat = new ChatService(messages, matches, socket, ai);

        var match = new Match();
        match.setId("demo");
        var user = new User();
        user.setId(UUID.randomUUID());
        user.setName("Fan");

        when(matches.findById("demo")).thenReturn(Optional.of(match));

        var error = assertThrows(ApiException.class, () -> chat.post("demo", "Total scam!", user));
        assertEquals(422, error.getStatus());
        verify(ai, never()).moderate(anyString());
    }

    private static Ball ball(int seq, int totalRuns) {
        var b = new Ball();
        b.setSeq(seq);
        b.setTotalRuns(totalRuns);
        return b;
    }
}
