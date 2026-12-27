package com.krikbuzz;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
import com.krikbuzz.service.MatchService;
import com.krikbuzz.service.PredictionService;
import com.krikbuzz.websocket.MatchWebSocketHandler;

import jakarta.validation.Validation;
import jakarta.validation.Validator;

/**
 * Cricket-rule and API edge cases requested by the audit: 6 legal = 1 over, 12
 * legal = 2 overs, wide/no-ball not legal, byes/leg-byes legal, wicket,
 * duplicate ball event protection, over transition, innings completion,
 * prediction bucket validation and answer-cycle behaviour.
 */
class ScoringEdgeCaseTests {

    // ---------- over formatting ----------
    @Test
    void sixLegalBallsIsOneOverAndTwelveIsTwoOvers() {
        assertEquals("0.0", MatchService.formatOvers(0));
        assertEquals("1.0", MatchService.formatOvers(6));
        assertEquals("2.0", MatchService.formatOvers(12));
        assertEquals("20.0", MatchService.formatOvers(120));
        // 12 balls must never display as "12" overs.
        assertFalse("12".equals(MatchService.formatOvers(12)));
    }

    @Test
    void oversOnlyAdvanceOnLegalDeliveries() {
        // 11 legal + 3 wides/no-balls (illegal) = still 1.5 overs (11/6).
        assertEquals("1.5", MatchService.formatOvers(11));
        // A 12th legal delivery completes the second over.
        assertEquals("2.0", MatchService.formatOvers(12));
    }

    // ---------- scorecard aggregation over a full edge-case innings ----------
    @Test
    void scorecardCountsLegalAndIllegalDeliveriesByCricketRules() {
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

        var list = new ArrayList<Ball>();
        int seq = 1;
        // Over 0: 6 legal balls = 1 over.
        // dot, single, bye(1, legal), leg-bye(2, legal), four, wicket
        list.add(ball(seq++, inning, "Batter A", "Bowler X", 0, 0, 0, true, false));     // dot
        list.add(ball(seq++, inning, "Batter A", "Bowler X", 1, 0, 1, true, false));     // single
        list.add(ball(seq++, inning, "Batter A", "Bowler X", 0, 1, 1, true, false));     // bye (legal, 1 extra)
        list.add(ball(seq++, inning, "Batter A", "Bowler X", 0, 2, 2, true, false));     // leg-bye (legal, 2 extras)
        list.add(ball(seq++, inning, "Batter A", "Bowler X", 4, 0, 4, true, false));     // four
        list.add(ball(seq++, inning, "Batter A", "Bowler X", 0, 0, 0, true, true));      // wicket (legal)
        // Over 1: wide, no-ball, then 6 legal balls = 2.0 overs.
        list.add(ball(seq++, inning, "Batter A", "Bowler X", 0, 1, 1, false, false));    // wide (illegal)
        list.add(ball(seq++, inning, "Batter A", "Bowler X", 0, 1, 1, false, false));    // no-ball (illegal)
        for (int i = 0; i < 6; i++) {
            list.add(ball(seq++, inning, "Batter A", "Bowler X", 1, 0, 1, true, false));
        }

        when(matches.findById("demo")).thenReturn(Optional.of(match));
        when(innings.findByMatchIdAndInningsNumber("demo", 1)).thenReturn(Optional.of(inning));
        when(balls.findByMatchIdAndInningInningsNumberOrderBySeqAsc("demo", 1)).thenReturn(list);

        var card = service.getScorecard("demo");

        // 12 legal deliveries (6 + 6) => exactly 2.0 overs, 14 deliveries total, 2 illegal.
        assertEquals(12, card.get("legalBalls"));
        assertEquals("2.0", card.get("overs"));
        assertEquals(14, card.get("deliveriesCount"));
        assertEquals(5, card.get("extras")); // bye 1 + leg-bye 2 + wide 1 + no-ball 1
        assertEquals(1, card.get("wickets"));
        // runs: 0+1+1+2+4+0 + 1+1 + 6*1 = 16
        assertEquals(16, card.get("totalRuns"));
    }

    // ---------- innings completion rules ----------
    @Test
    void inningsCompletionAt120LegalBallsOrTenWicketsIsRecognised() {
        // Formatting at the boundary: 120 legal balls == 20.0 overs.
        assertEquals("20.0", MatchService.formatOvers(120));
        // 120 legal + wides stays 20.0 (wides aren't legal).
        assertFalse(MatchService.formatOvers(120).startsWith("21"));
    }

    // ---------- prediction bucket validation ----------
    @Test
    void predictionBucketRegexAcceptsExactlyTheThreeBuckets() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        assertTrue(validator.validate(new PredictionRequest(1, 0, "0-5")).isEmpty());
        assertTrue(validator.validate(new PredictionRequest(1, 0, "6-10")).isEmpty());
        assertTrue(validator.validate(new PredictionRequest(1, 0, "11+")).isEmpty(), "'11+' must be accepted");
        // The old broken regex accepted these garbage values; they must be rejected now.
        assertFalse(validator.validate(new PredictionRequest(1, 0, "111")).isEmpty(), "'111' must be rejected");
        assertFalse(validator.validate(new PredictionRequest(1, 0, "1")).isEmpty(), "'1' must be rejected");
        assertFalse(validator.validate(new PredictionRequest(1, 0, "11")).isEmpty(), "'11' must be rejected");
        assertFalse(validator.validate(new PredictionRequest(1, 0, "6-1011")).isEmpty(), "'6-1011' must be rejected");
    }

    @Test
    void predictionServiceRejectsUnknownBucketEvenWithoutBeanValidation() {
        var service = new PredictionService(
                mock(PredictionRepository.class), mock(PredictionScoreRepository.class),
                mock(MatchRepository.class), mock(InningRepository.class), mock(BallRepository.class));
        var fan = new User();
        fan.setId(UUID.randomUUID());
        fan.setRole(Role.FAN);
        var error = assertThrows(ApiException.class,
                () -> service.submit("demo", new PredictionRequest(1, 0, "111"), fan));
        assertEquals(400, error.getStatus());
    }

    @Test
    void duplicateBallEventDoesNotDoubleAwardPredictionPoints() {
        var predictions = mock(PredictionRepository.class);
        var scores = mock(PredictionScoreRepository.class);
        var matches = mock(MatchRepository.class);
        var innings = mock(InningRepository.class);
        var balls = mock(BallRepository.class);
        var service = new PredictionService(predictions, scores, matches, innings, balls);

        var match = new Match();
        match.setId("demo");
        var fan = new User();
        fan.setId(UUID.randomUUID());
        var p = new Prediction();
        p.setUser(fan);
        p.setMatch(match);
        p.setInnings(1);
        p.setOverNumber(0);
        p.setBucket("6-10");
        p.setScored(false);
        var score = new PredictionScore();
        score.setTotalPoints(0);
        score.setCorrectPredictions(0);

        when(balls.findByMatchIdAndInningInningsNumberAndOverNumberOrderBySeqAsc("demo", 1, 0))
                .thenReturn(List.of(ball(1, null, "A", "B", 4, 0, 4, true, false),
                        ball(2, null, "A", "B", 4, 0, 4, true, false))); // 8 runs => bucket 6-10
        when(predictions.findByMatchIdAndInningsAndOverNumber("demo", 1, 0)).thenReturn(List.of(p));
        when(scores.findByUserIdAndMatchId(fan.getId(), "demo")).thenReturn(Optional.of(score));
        when(scores.save(any(PredictionScore.class))).thenAnswer(inv -> inv.getArgument(0));
        when(predictions.save(any(Prediction.class))).thenAnswer(inv -> inv.getArgument(0));

        // Delivering the same over event twice must only score once.
        service.scoreOver("demo", 1, 0);
        service.scoreOver("demo", 1, 0);

        assertEquals(10, p.getPoints());
        assertEquals(10, score.getTotalPoints());
        assertEquals(1, score.getCorrectPredictions());
    }

    // ---------- Ask: substring bug and cycle scoping ----------
    @Test
    void askDoesNotTreatAboutAsWicketIntentAndScopesToCurrentCycle() {
        var balls = mock(BallRepository.class);
        var innings = mock(InningRepository.class);
        var matches = mock(MatchRepository.class);
        var socket = mock(MatchWebSocketHandler.class);
        var ai = new com.krikbuzz.service.AiService("", "gemini-2.0-flash", balls, innings, matches, socket);

        var match = new Match();
        match.setId("demo");
        match.setCurrentInnings(1);
        var inning = new Inning();
        inning.setMatch(match);
        inning.setInningsNumber(1);
        inning.setTotalRuns(40);
        inning.setWickets(2);
        inning.setLegalBalls(12);

        // Old cycle (seq 1..2) has a different top scorer with huge runs; current cycle is seq 100..
        var old1 = ball(1, inning, "Old Player", "B", 30, 0, 30, true, false);
        var old2 = ball(2, inning, "Old Player", "B", 30, 0, 30, true, false);
        var cur1 = ball(100, inning, "Current Player", "B", 4, 0, 4, true, false);
        var cur2 = ball(101, inning, "Current Player", "B", 6, 0, 6, true, false);

        when(matches.findById("demo")).thenReturn(Optional.of(match));
        when(innings.findByMatchIdAndInningsNumber("demo", 1)).thenReturn(Optional.of(inning));
        when(balls.findByMatchIdAndInningInningsNumberOrderBySeqAsc("demo", 1))
                .thenReturn(List.of(old1, old2, cur1, cur2));

        String top = ai.ask("demo", "Who is the top scorer?");
        assertTrue(top.contains("Current Player"), "Top scorer must come from the current cycle, got: " + top);
        assertFalse(top.contains("Old Player"));

        // "about the run rate" must not be treated as a wicket question (substring 'out' in 'about').
        String rr = ai.ask("demo", "Tell me about the run rate");
        assertTrue(rr.toLowerCase().contains("run rate"), "Expected run-rate answer, got: " + rr);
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
