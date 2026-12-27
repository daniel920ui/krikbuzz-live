package com.krikbuzz;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import com.krikbuzz.controller.AdminController;
import com.krikbuzz.dto.ApiDtos.PredictionRequest;
import com.krikbuzz.entity.Ball;
import com.krikbuzz.entity.Inning;
import com.krikbuzz.entity.Match;
import com.krikbuzz.entity.Prediction;
import com.krikbuzz.entity.PredictionScore;
import com.krikbuzz.entity.Role;
import com.krikbuzz.entity.User;
import com.krikbuzz.exception.ApiException;
import com.krikbuzz.repository.BallRepository;
import com.krikbuzz.repository.InningRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.repository.PredictionRepository;
import com.krikbuzz.repository.PredictionScoreRepository;
import com.krikbuzz.service.AiService;
import com.krikbuzz.service.PredictionService;
import com.krikbuzz.service.SimulatorService;
import com.krikbuzz.websocket.MatchWebSocketHandler;

import reactor.core.publisher.Mono;

@SpringBootTest(properties = {"SPORTMONKS_API_TOKEN=", "app.simulator.enabled=false"})
@ActiveProfiles("test")
class Phase1RegressionTests {

    @Autowired SimulatorService simulator;
    @Autowired MatchRepository matches;
    @Autowired InningRepository innings;
    @Autowired BallRepository balls;

    @Test
    void wideOrNoBallAsFirstDeliveryLocksOverEvenWhenLegalBallsIsZero() {
        var predictions = mock(PredictionRepository.class);
        var scores = mock(PredictionScoreRepository.class);
        var matchRepo = mock(MatchRepository.class);
        var inningRepo = mock(InningRepository.class);
        var ballRepo = mock(BallRepository.class);
        var service = new PredictionService(predictions, scores, matchRepo, inningRepo, ballRepo);

        var match = new Match();
        match.setId("demo");
        match.setStatus("LIVE");
        var inning = new Inning();
        inning.setMatch(match);
        inning.setInningsNumber(1);
        inning.setLegalBalls(0); // Still zero because first ball was illegal (wide/no-ball)
        inning.setStatus("LIVE");

        var firstIllegalBall = new Ball();
        firstIllegalBall.setMatch(match);
        firstIllegalBall.setInning(inning);
        firstIllegalBall.setSeq(1);
        firstIllegalBall.setOverNumber(0);
        firstIllegalBall.setBallNumber(1);
        firstIllegalBall.setLegal(false);
        firstIllegalBall.setExtras(1);
        firstIllegalBall.setTotalRuns(1);

        var fan = new User();
        fan.setId(UUID.randomUUID());
        fan.setRole(Role.FAN);

        when(matchRepo.findById("demo")).thenReturn(Optional.of(match));
        when(inningRepo.findByMatchIdAndInningsNumber("demo", 1)).thenReturn(Optional.of(inning));
        when(ballRepo.findTopByMatchIdOrderBySeqDesc("demo")).thenReturn(Optional.of(firstIllegalBall));
        when(predictions.findByUserIdAndMatchIdAndInningsAndOverNumber(fan.getId(), "demo", 1, 1))
                .thenReturn(Optional.empty());
        when(predictions.save(any(Prediction.class))).thenAnswer(inv -> inv.getArgument(0));

        // Over 0 MUST be locked even though legalBalls == 0.
        var locked = assertThrows(ApiException.class,
                () -> service.submit("demo", new PredictionRequest(1, 0, "6-10"), fan));
        assertEquals(422, locked.getStatus());

        // Over 1 (next over) MUST be open.
        var saved = service.submit("demo", new PredictionRequest(1, 1, "6-10"), fan);
        assertEquals(1, saved.getOverNumber());
    }

    @Test
    void nextOverOpensAfterOverCompletionAndResetsForNewInnings() {
        var predictions = mock(PredictionRepository.class);
        var scores = mock(PredictionScoreRepository.class);
        var matchRepo = mock(MatchRepository.class);
        var inningRepo = mock(InningRepository.class);
        var ballRepo = mock(BallRepository.class);
        var service = new PredictionService(predictions, scores, matchRepo, inningRepo, ballRepo);

        var match = new Match();
        match.setId("demo");
        match.setStatus("LIVE");
        var inning1 = new Inning();
        inning1.setMatch(match);
        inning1.setInningsNumber(1);
        inning1.setLegalBalls(6); // Over 0 completed; over 1 has NOT started yet
        inning1.setStatus("LIVE");
        var lastBallOfOver0 = new Ball();
        lastBallOfOver0.setInning(inning1);
        lastBallOfOver0.setOverNumber(0);
        lastBallOfOver0.setSeq(6);

        var fan = new User();
        fan.setId(UUID.randomUUID());
        fan.setRole(Role.FAN);

        when(matchRepo.findById("demo")).thenReturn(Optional.of(match));
        when(inningRepo.findByMatchIdAndInningsNumber("demo", 1)).thenReturn(Optional.of(inning1));
        when(ballRepo.findTopByMatchIdOrderBySeqDesc("demo")).thenReturn(Optional.of(lastBallOfOver0));
        when(predictions.findByUserIdAndMatchIdAndInningsAndOverNumber(fan.getId(), "demo", 1, 1))
                .thenReturn(Optional.empty());
        when(predictions.save(any(Prediction.class))).thenAnswer(inv -> inv.getArgument(0));

        var savedOver1 = service.submit("demo", new PredictionRequest(1, 1, "0-5"), fan);
        assertEquals(1, savedOver1.getOverNumber());

        // Wide as first ball of over 1 locks over 1 immediately even though legalBalls is still 6.
        var wideInOver1 = new Ball();
        wideInOver1.setInning(inning1);
        wideInOver1.setOverNumber(1);
        wideInOver1.setSeq(7);
        wideInOver1.setLegal(false);
        when(ballRepo.findTopByMatchIdOrderBySeqDesc("demo")).thenReturn(Optional.of(wideInOver1));
        var lockedOver1 = assertThrows(ApiException.class,
                () -> service.submit("demo", new PredictionRequest(1, 1, "0-5"), fan));
        assertEquals(422, lockedOver1.getStatus());

        // Start of innings 2 over 0 must be OPEN even though latest ball is from innings 1.
        var inning2 = new Inning();
        inning2.setMatch(match);
        inning2.setInningsNumber(2);
        inning2.setLegalBalls(0);
        inning2.setStatus("LIVE");
        when(inningRepo.findByMatchIdAndInningsNumber("demo", 2)).thenReturn(Optional.of(inning2));
        when(predictions.findByUserIdAndMatchIdAndInningsAndOverNumber(fan.getId(), "demo", 2, 0))
                .thenReturn(Optional.empty());
        var savedInn2 = service.submit("demo", new PredictionRequest(2, 0, "11+"), fan);
        assertEquals(2, savedInn2.getInnings());
        assertEquals(0, savedInn2.getOverNumber());
    }

    @Test
    void predictionScoringCoversExactAdjacentNonAdjacentAndPreventsDoubleScoring() {
        var predictions = mock(PredictionRepository.class);
        var scores = mock(PredictionScoreRepository.class);
        var matchRepo = mock(MatchRepository.class);
        var inningRepo = mock(InningRepository.class);
        var ballRepo = mock(BallRepository.class);
        var service = new PredictionService(predictions, scores, matchRepo, inningRepo, ballRepo);

        var match = new Match();
        match.setId("demo");

        // Current over total = 3 runs (bucket "0-5"). Earlier cycle at seq 1..2 had 15 runs (must be ignored).
        var oldBall = ball(1, 15, 1, 0);
        var cur1 = ball(100, 1, 1, 0);
        var cur2 = ball(101, 2, 1, 0);

        var pExact = prediction(match, 1, 0, "0-5");
        var pAdjacent = prediction(match, 1, 0, "6-10");
        var pWrong = prediction(match, 1, 0, "11+");

        var sExact = new PredictionScore();
        var sAdj = new PredictionScore();
        var sWrong = new PredictionScore();

        when(ballRepo.findByMatchIdAndInningInningsNumberAndOverNumberOrderBySeqAsc("demo", 1, 0))
                .thenReturn(List.of(oldBall, cur1, cur2));
        when(predictions.findByMatchIdAndInningsAndOverNumber("demo", 1, 0))
                .thenReturn(List.of(pExact, pAdjacent, pWrong));
        when(scores.findByUserIdAndMatchId(pExact.getUser().getId(), "demo")).thenReturn(Optional.of(sExact));
        when(scores.findByUserIdAndMatchId(pAdjacent.getUser().getId(), "demo")).thenReturn(Optional.of(sAdj));
        when(scores.findByUserIdAndMatchId(pWrong.getUser().getId(), "demo")).thenReturn(Optional.of(sWrong));

        service.scoreOver("demo", 1, 0);
        // Re-scoring the same over must NOT award points twice.
        service.scoreOver("demo", 1, 0);

        assertEquals(10, pExact.getPoints());
        assertEquals(10, sExact.getTotalPoints());
        assertEquals(1, sExact.getCorrectPredictions());

        assertEquals(3, pAdjacent.getPoints());
        assertEquals(3, sAdj.getTotalPoints());
        assertEquals(0, sAdj.getCorrectPredictions());

        assertEquals(0, pWrong.getPoints());
        assertEquals(0, sWrong.getTotalPoints());
        assertEquals(0, sWrong.getCorrectPredictions());
    }

    @Test
    void concurrentSimulatorCallsProduceUniqueSeqAndNeverModifyRealMatches() throws Exception {
        // Unwrap Spring CGLIB proxy so we toggle simulatorEnabled on the real target bean.
        Object target = org.springframework.test.util.AopTestUtils.getTargetObject(simulator);
        Field enabledField = SimulatorService.class.getDeclaredField("simulatorEnabled");
        enabledField.setAccessible(true);
        boolean previous = enabledField.getBoolean(target);
        enabledField.setBoolean(target, true);
        try {
            var beforeBalls = balls.findByMatchIdOrderBySeqAsc("demo");
            int threads = 6;
            var latch = new CountDownLatch(1);
            var pool = Executors.newFixedThreadPool(threads);
            var futures = new ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    try {
                        latch.await();
                        simulator.generate();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }));
            }
            latch.countDown();
            for (var f : futures) f.get(10, TimeUnit.SECONDS);
            pool.shutdown();

            var afterBalls = balls.findByMatchIdOrderBySeqAsc("demo");
            var seenSeqs = new HashSet<Integer>();
            for (var b : afterBalls) {
                assertTrue(seenSeqs.add(b.getSeq()), "Duplicate seq detected: " + b.getSeq());
            }
            assertEquals(beforeBalls.size() + threads, afterBalls.size());

            // Verify persisted inning totals agree with the generated balls.
            var match = matches.findById("demo").orElseThrow();
            var inn = innings.findByMatchIdAndInningsNumber("demo", match.getCurrentInnings()).orElseThrow();
            var innBalls = balls.findByMatchIdAndInningInningsNumberOrderBySeqAsc("demo", inn.getInningsNumber());
            int sumRuns = innBalls.stream().mapToInt(Ball::getTotalRuns).sum();
            int sumWickets = (int) innBalls.stream().filter(b -> Boolean.TRUE.equals(b.getWicket())).count();
            int sumLegal = (int) innBalls.stream().filter(b -> Boolean.TRUE.equals(b.getLegal())).count();
            assertEquals(sumRuns, inn.getTotalRuns());
            assertEquals(sumWickets, inn.getWickets());
            assertEquals(sumLegal, inn.getLegalBalls());

            // AdminController must block simulation on any real Sportmonks match ID.
            var admin = new AdminController(simulator);
            assertEquals("unsupported", admin.simulate("67365").get("status"));
            assertEquals("unsupported", admin.start("67365").get("status"));
            assertEquals("unsupported", admin.stop("67365").get("status"));
        } finally {
            enabledField.setBoolean(target, previous);
        }
    }

    @Test
    void simulatorCreditsEachDeliveryToTheBatsmanActuallyOnStrikeAndExposesBothBatsmen() throws Exception {
        Object target = org.springframework.test.util.AopTestUtils.getTargetObject(simulator);
        Field enabledField = SimulatorService.class.getDeclaredField("simulatorEnabled");
        enabledField.setAccessible(true);
        boolean previous = enabledField.getBoolean(target);
        enabledField.setBoolean(target, true);
        try {
            // Produce one full over (6 legal balls plus wides/no-balls) through the real simulator.
            int startLegal = currentLegalBalls();
            for (int i = 0; i < 12; i++) {
                simulator.generate();
                if (currentLegalBalls() >= startLegal + 6) break;
            }
            var match = matches.findById("demo").orElseThrow();
            var inn = innings.findByMatchIdAndInningsNumber("demo", match.getCurrentInnings()).orElseThrow();
            var cycle = currentCycle(inn.getInningsNumber());
            assertTrue(cycle.size() >= 6, "Expected at least a full over of deliveries");

            // The persisted batsman on each ball must equal the striker derived from the balls before it.
            var order = java.util.Arrays.asList(com.krikbuzz.service.BattingOrder.forTeam(inn.getBattingTeam()));
            for (int i = 0; i < cycle.size(); i++) {
                var stateBefore = com.krikbuzz.service.BattingState.replay(order, cycle.subList(0, i));
                assertEquals(stateBefore.striker(), cycle.get(i).getBatsman(),
                        "Ball seq " + cycle.get(i).getSeq() + " must be credited to the batsman on strike");
            }

            // The match API exposes both active batsmen with their stats, derived from the same balls.
            var matchService = new com.krikbuzz.service.MatchService(matches, innings, balls);
            var summary = matchService.getMatch("demo");
            assertTrue(summary.containsKey("striker"), "match summary must expose the striker");
            assertTrue(summary.containsKey("nonStriker"), "match summary must expose the non-striker");
            var striker = (java.util.Map<String, Object>) summary.get("striker");
            var nonStriker = (java.util.Map<String, Object>) summary.get("nonStriker");
            assertEquals(Boolean.TRUE, striker.get("striker"));
            assertEquals(Boolean.FALSE, nonStriker.get("striker"));
            assertTrue(striker.get("name") != null && nonStriker.get("name") != null);
            assertTrue(!striker.get("name").equals(nonStriker.get("name")), "Striker and non-striker must be different batsmen");

            var card = matchService.getScorecard("demo");
            var batting = (java.util.List<java.util.Map<String, Object>>) card.get("batting");
            // The card lists the batters who have faced deliveries; right after a wicket the incoming
            // striker may not have faced one yet, so only require the flag when he is listed.
            boolean strikerInCard = batting.stream().anyMatch(row -> striker.get("name").equals(row.get("name")));
            if (strikerInCard) {
                assertTrue(batting.stream().anyMatch(row -> Boolean.TRUE.equals(row.get("striker"))), "scorecard must mark a striker");
            }
            assertTrue(card.containsKey("striker") && card.containsKey("nonStriker"));
            for (var row : batting) {
                // Stats come only from persisted balls: strike rate matches runs/balls.
                int runs = ((Number) row.get("runs")).intValue();
                int faced = ((Number) row.get("balls")).intValue();
                double expected = faced == 0 ? 0.0 : runs * 100.0 / faced;
                assertEquals(String.format(java.util.Locale.ROOT, "%.1f", expected), row.get("strikeRate"));
            }
        } finally {
            enabledField.setBoolean(target, previous);
        }
    }

    private int currentLegalBalls() {
        var match = matches.findById("demo").orElseThrow();
        return innings.findByMatchIdAndInningsNumber("demo", match.getCurrentInnings())
                .map(Inning::getLegalBalls).orElse(0);
    }

    private List<Ball> currentCycle(int inningsNumber) {
        var list = balls.findByMatchIdAndInningInningsNumberOrderBySeqAsc("demo", inningsNumber);
        if (list.isEmpty()) return list;
        int start = list.size() - 1;
        int prev = list.get(start).getSeq();
        for (int i = start - 1; i >= 0; i--) {
            int cur = list.get(i).getSeq();
            if (prev - cur > 1) break;
            start = i;
            prev = cur;
        }
        return list.subList(start, list.size());
    }

    @Test
    void aiCommentarySuccess429TimeoutAnd500DoNotBreakSocketOrPersistence() throws Exception {
        var match = new Match();
        match.setId("demo");
        var inning = new Inning();
        inning.setInningsNumber(1);
        var ball = ball(42, 4, 1, 0);
        ball.setId(UUID.randomUUID());
        ball.setMatch(match);
        ball.setInning(inning);
        ball.setOverNumber(0);
        ball.setBallNumber(1);
        ball.setWicket(false);
        ball.setLegal(true);
        ball.setExtras(0);
        ball.setBatsmanRuns(4);
        ball.setBatsman("R. Sharma");
        ball.setBowler("P. Cummins");

        // 1. Success path broadcasts GEMINI commentary and persists aiGenerated=true.
        var ballRepoOk = mock(BallRepository.class);
        var socketOk = mock(MatchWebSocketHandler.class);
        when(ballRepoOk.findById(ball.getId())).thenReturn(Optional.of(ball));
        var aiOk = aiWithResponse(ballRepoOk, socketOk,
                Mono.just(ClientResponse.create(HttpStatus.OK)
                        .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .body("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"Crisp boundary through cover.\"}]}}]}")
                        .build()));
        aiOk.generateCommentaryAsync(42, "fallback", "demo", ball, 1);
        assertTrue(Boolean.TRUE.equals(ball.getAiGenerated()));
        assertEquals("Crisp boundary through cover.", ball.getAiCommentary());
        verify(socketOk).broadcast(org.mockito.ArgumentMatchers.eq("demo"), any());

        // 2. HTTP 429 triggers fallback and does NOT broadcast fake GEMINI commentary.
        var ball429 = copyBall(ball);
        var repo429 = mock(BallRepository.class);
        var socket429 = mock(MatchWebSocketHandler.class);
        when(repo429.findById(ball429.getId())).thenReturn(Optional.of(ball429));
        var ai429 = aiWithResponse(repo429, socket429,
                Mono.just(ClientResponse.create(HttpStatus.TOO_MANY_REQUESTS)
                        .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .body("{\"error\":{\"status\":\"RESOURCE_EXHAUSTED\",\"message\":\"quota\"}}")
                        .build()));
        ai429.generateCommentaryAsync(43, "fallback 429", "demo", ball429, 1);
        assertEquals("fallback 429", ball429.getAiCommentary());
        assertEquals(429, ai429.diagnostics().get("lastGeminiRequestStatus"));
        verify(socket429, never()).broadcast(any(), any());

        // 3. A provider HTTP 500 triggers the provider-server fallback cleanly.
        var ball500 = copyBall(ball);
        var repo500 = mock(BallRepository.class);
        var socket500 = mock(MatchWebSocketHandler.class);
        when(repo500.findById(ball500.getId())).thenReturn(Optional.of(ball500));
        var ai500 = aiWithResponse(repo500, socket500,
                Mono.just(ClientResponse.create(HttpStatus.INTERNAL_SERVER_ERROR)
                        .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .body("{\"error\":{\"status\":\"INTERNAL\",\"message\":\"provider unavailable\"}}")
                        .build()));
        ai500.generateCommentaryAsync(44, "fallback 500", "demo", ball500, 1);
        assertEquals("fallback 500", ball500.getAiCommentary());
        assertEquals("PROVIDER_SERVER_ERROR", ai500.diagnostics().get("lastErrorCategory"));
        verify(socket500, never()).broadcast(any(), any());

        // 4. A timeout also triggers fallback cleanly without throwing.
        var ballErr = copyBall(ball);
        var repoErr = mock(BallRepository.class);
        var socketErr = mock(MatchWebSocketHandler.class);
        when(repoErr.findById(ballErr.getId())).thenReturn(Optional.of(ballErr));
        var aiErr = aiWithResponse(repoErr, socketErr,
                Mono.never());
        aiErr.generateCommentaryAsync(45, "fallback err", "demo", ballErr, 1);
        assertEquals("fallback err", ballErr.getAiCommentary());
        verify(socketErr, never()).broadcast(any(), any());
    }

    @Test
    void askUsesConfiguredGeminiClientAndReturnsGroundedAnswer() throws Exception {
        var ballRepo = mock(BallRepository.class);
        var inningsRepo = mock(InningRepository.class);
        var matchRepo = mock(MatchRepository.class);
        var socket = mock(MatchWebSocketHandler.class);
        var match = new Match();
        match.setId("demo");
        match.setCurrentInnings(1);
        match.setTeamA("India");
        match.setTeamB("Australia");
        var inning = new Inning();
        inning.setMatch(match);
        inning.setInningsNumber(1);
        inning.setTotalRuns(84);
        inning.setWickets(3);
        inning.setLegalBalls(60);
        when(matchRepo.findById("demo")).thenReturn(Optional.of(match));
        when(inningsRepo.findByMatchIdAndInningsNumber("demo", 1)).thenReturn(Optional.of(inning));
        when(ballRepo.findByMatchIdAndInningInningsNumberOrderBySeqAsc("demo", 1)).thenReturn(List.of());

        var request = new java.util.concurrent.atomic.AtomicReference<org.springframework.web.reactive.function.client.ClientRequest>();
        var client = WebClient.builder().exchangeFunction(req -> {
            request.set(req);
            return Mono.just(ClientResponse.create(HttpStatus.OK)
                    .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                    .body("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"India are 84 for 3 after 10 overs.\"}]}}]}")
                    .build());
        }).build();
        var ai = new AiService("test-only-key", "gemini-2.0-flash", ballRepo, inningsRepo, matchRepo, socket);
        Field clientField = AiService.class.getDeclaredField("geminiClient");
        clientField.setAccessible(true);
        clientField.set(ai, client);

        assertEquals("India are 84 for 3 after 10 overs.", ai.ask("demo", "What is the score?"));
        assertEquals("/v1beta/models/gemini-2.0-flash:generateContent", request.get().url().getPath());
        assertEquals("test-only-key", request.get().headers().getFirst("x-goog-api-key"));
    }

    private static AiService aiWithResponse(BallRepository ballRepo, MatchWebSocketHandler socket,
                                            Mono<ClientResponse> response) throws Exception {
        var ai = new AiService("test-key", "gemini-2.0-flash",
                ballRepo, mock(InningRepository.class), mock(MatchRepository.class), socket);
        var client = WebClient.builder().exchangeFunction(req -> response).build();
        Field f = AiService.class.getDeclaredField("geminiClient");
        f.setAccessible(true);
        f.set(ai, client);
        return ai;
    }

    private static Ball ball(int seq, int totalRuns, int inningsNumber, int overNumber) {
        var inn = new Inning();
        inn.setInningsNumber(inningsNumber);
        var b = new Ball();
        b.setSeq(seq);
        b.setTotalRuns(totalRuns);
        b.setInning(inn);
        b.setOverNumber(overNumber);
        return b;
    }

    private static Ball copyBall(Ball src) {
        var b = new Ball();
        b.setId(UUID.randomUUID());
        b.setSeq(src.getSeq());
        b.setMatch(src.getMatch());
        b.setInning(src.getInning());
        b.setOverNumber(src.getOverNumber());
        b.setBallNumber(src.getBallNumber());
        b.setTotalRuns(src.getTotalRuns());
        b.setWicket(src.getWicket());
        b.setLegal(src.getLegal());
        b.setExtras(src.getExtras());
        b.setBatsmanRuns(src.getBatsmanRuns());
        b.setBatsman(src.getBatsman());
        b.setBowler(src.getBowler());
        b.setAiGenerated(false);
        return b;
    }

    private static Prediction prediction(Match match, int innings, int over, String bucket) {
        var user = new User();
        user.setId(UUID.randomUUID());
        var p = new Prediction();
        p.setUser(user);
        p.setMatch(match);
        p.setInnings(innings);
        p.setOverNumber(over);
        p.setBucket(bucket);
        p.setScored(false);
        return p;
    }
}
