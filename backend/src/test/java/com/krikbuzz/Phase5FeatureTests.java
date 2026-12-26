package com.krikbuzz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import com.krikbuzz.entity.Ball;
import com.krikbuzz.entity.Inning;
import com.krikbuzz.entity.Match;
import com.krikbuzz.exception.ApiException;
import com.krikbuzz.repository.BallRepository;
import com.krikbuzz.repository.InningRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.security.AuthRateLimiter;
import com.krikbuzz.service.AiService;
import com.krikbuzz.service.MatchService;
import com.krikbuzz.websocket.MatchWebSocketHandler;

import reactor.core.publisher.Mono;

class Phase5FeatureTests {

    @Test
    @SuppressWarnings("unchecked")
    void scorecardAggregatesOver80DeliveriesDistinguishingExtrasAndLegalBalls() {
        var matches = mock(MatchRepository.class);
        var innings = mock(InningRepository.class);
        var balls = mock(BallRepository.class);
        var service = new MatchService(matches, innings, balls);

        var match = new Match();
        match.setId("demo");
        match.setTeamA("India");
        match.setTeamB("Australia");
        match.setCurrentInnings(1);
        var inning = new Inning();
        inning.setInningsNumber(1);
        inning.setBattingTeam("India");

        // Include an old cycle ball at seq=1 (must be excluded by contiguous block check).
        var oldCycle = ball(1, inning, "Old", "OldB", 6, 0, 6, true, false);
        var list = new ArrayList<Ball>();
        list.add(oldCycle);

        // Current cycle: seq 200..299 (100 deliveries: 90 legal + 10 illegal extras).
        for (int i = 0; i < 100; i++) {
            int seq = 200 + i;
            if (i % 10 == 0) {
                // 10 wides/no-balls: +1 extra, legal=false
                list.add(ball(seq, inning, "R. Sharma", "P. Cummins", 0, 1, 1, false, false));
            } else if (i % 15 == 1) {
                list.add(ball(seq, inning, "R. Sharma", "P. Cummins", 4, 0, 4, true, false));
            } else if (i == 99) {
                list.add(ball(seq, inning, "V. Kohli", "M. Starc", 0, 0, 0, true, true));
            } else {
                list.add(ball(seq, inning, "V. Kohli", "M. Starc", 1, 0, 1, true, false));
            }
        }

        when(matches.findById("demo")).thenReturn(Optional.of(match));
        when(innings.findByMatchIdAndInningsNumber("demo", 1)).thenReturn(Optional.of(inning));
        when(balls.findByMatchIdAndInningInningsNumberOrderBySeqAsc("demo", 1)).thenReturn(list);

        Map<String, Object> card = service.getScorecard("demo");
        assertEquals(100, card.get("deliveriesCount"));
        assertEquals(90, card.get("legalBalls"));
        assertEquals("15.0", card.get("overs"));
        assertEquals(10, card.get("extras"));
        assertEquals(1, card.get("wickets"));

        var batting = (List<Map<String, Object>>) card.get("batting");
        assertEquals(2, batting.size());
        var bowling = (List<Map<String, Object>>) card.get("bowling");
        assertEquals(2, bowling.size());
    }

    @Test
    void authRateLimiterEnforcesLimitAndHandlesConcurrency() throws Exception {
        var limiter = new AuthRateLimiter(5);
        int threads = 12;
        var gate = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(threads);
        var allowed = new AtomicInteger();
        var rejected = new AtomicInteger();
        var futures = new ArrayList<java.util.concurrent.Future<?>>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                try {
                    gate.await();
                    limiter.checkAllowed("login:127.0.0.1");
                    allowed.incrementAndGet();
                } catch (ApiException e) {
                    if (e.getStatus() == 429) rejected.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
        }
        gate.countDown();
        for (var f : futures) f.get(5, TimeUnit.SECONDS);
        pool.shutdown();

        assertEquals(5, allowed.get());
        assertEquals(7, rejected.get());

        // Separate key (signup) has its own bucket.
        limiter.checkAllowed("signup:127.0.0.1");
        assertEquals(429, assertThrows(ApiException.class, () -> limiter.checkAllowed("login:127.0.0.1")).getStatus());
    }

    @Test
    void askWithGeminiHandlesSuccess429500TimeoutAndRefusal() throws Exception {
        var match = new Match();
        match.setId("demo");
        match.setTeamA("India");
        match.setTeamB("Australia");
        match.setCurrentInnings(1);
        var inning = new Inning();
        inning.setInningsNumber(1);
        inning.setTotalRuns(72);
        inning.setWickets(2);
        inning.setLegalBalls(48);

        var matches = mock(MatchRepository.class);
        var innings = mock(InningRepository.class);
        var balls = mock(BallRepository.class);
        when(matches.findById("demo")).thenReturn(Optional.of(match));
        when(innings.findByMatchIdAndInningsNumber("demo", 1)).thenReturn(Optional.of(inning));
        when(balls.findByMatchIdAndInningInningsNumberOrderBySeqAsc("demo", 1)).thenReturn(List.of());

        // 1. Success returns grounded Gemini sentence.
        var aiOk = aiWithMockResponse(balls, innings, matches,
                Mono.just(ClientResponse.create(HttpStatus.OK)
                        .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .body("{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"India are 72/2 after 8.0 overs.\"}]}}]}")
                        .build()));
        assertEquals("India are 72/2 after 8.0 overs.", aiOk.ask("demo", "what is the score?"));

        // 2. HTTP 429 falls back safely to verified DB answer.
        var ai429 = aiWithMockResponse(balls, innings, matches,
                Mono.just(ClientResponse.create(HttpStatus.TOO_MANY_REQUESTS)
                        .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .body("{\"error\":{\"status\":\"RESOURCE_EXHAUSTED\",\"message\":\"quota\"}}")
                        .build()));
        assertTrue(ai429.ask("demo", "score?").contains("72 runs"));

        // 3. HTTP 500 falls back safely.
        var ai500 = aiWithMockResponse(balls, innings, matches,
                Mono.just(ClientResponse.create(HttpStatus.INTERNAL_SERVER_ERROR)
                        .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                        .body("{\"error\":{\"status\":\"INTERNAL\",\"message\":\"boom\"}}")
                        .build()));
        assertTrue(ai500.ask("demo", "score?").contains("72 runs"));

        // 4. Timeout / network error falls back safely.
        var aiTimeout = aiWithMockResponse(balls, innings, matches,
                Mono.error(new RuntimeException("Read timeout")));
        assertTrue(aiTimeout.ask("demo", "score?").contains("72 runs"));

        // 5. Unsupported question is refused without calling Gemini.
        assertTrue(aiOk.ask("demo", "Who will win next year's trophy?").contains("only answer questions"));
    }

    private static AiService aiWithMockResponse(BallRepository balls, InningRepository innings,
                                                MatchRepository matches, Mono<ClientResponse> response) throws Exception {
        var ai = new AiService("test-key", "gemini-2.0-flash",
                balls, innings, matches, mock(MatchWebSocketHandler.class));
        Field f = AiService.class.getDeclaredField("geminiClient");
        f.setAccessible(true);
        f.set(ai, WebClient.builder().exchangeFunction(req -> response).build());
        return ai;
    }

    private static Ball ball(int seq, Inning inn, String batsman, String bowler,
                             int batsmanRuns, int extras, int totalRuns, boolean legal, boolean wicket) {
        var b = new Ball();
        b.setSeq(seq);
        b.setInning(inn);
        b.setBatsman(batsman);
        b.setBowler(bowler);
        b.setBatsmanRuns(batsmanRuns);
        b.setExtras(extras);
        b.setTotalRuns(totalRuns);
        b.setLegal(legal);
        b.setWicket(wicket);
        return b;
    }
}
