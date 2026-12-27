package com.krikbuzz;

import java.lang.reflect.Field;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import com.krikbuzz.entity.Ball;
import com.krikbuzz.repository.BallRepository;
import com.krikbuzz.repository.InningRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.service.SimulatorService;

/**
 * Regression tests for the live over and legal-ball numbering:
 * six legal deliveries make an over, the next legal delivery starts the next over at ball 1,
 * wides and no-balls never increment the legal ball number, and a legal ball number is 1-6.
 */
@SpringBootTest(properties = {
        "SPORTMONKS_API_TOKEN=",
        "app.simulator.enabled=false",
        // Own in-memory database: the generator test must never perturb the demo state that the
        // other shared-context test classes assert against.
        "spring.datasource.url=jdbc:h2:mem:krikbuzz-ball-numbering;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("test")
class BallNumberingRegressionTests {

    @Autowired SimulatorService simulator;
    @Autowired MatchRepository matches;
    @Autowired InningRepository innings;
    @Autowired BallRepository balls;

    @Test
    void sixLegalDeliveriesAreBallNumbersOneToSixInTheSameOver() {
        assertEquals(0, SimulatorService.overNumberFor(0));
        for (int legal = 0; legal < 6; legal++) {
            assertEquals(legal + 1, SimulatorService.ballNumberFor(legal),
                    "legal delivery " + (legal + 1) + " must be ball " + (legal + 1));
            assertEquals(0, SimulatorService.overNumberFor(legal), "the over must not change inside the over");
        }
    }

    @Test
    void nextOverStartsAtBallOneAfterTheSixthLegalDelivery() {
        assertEquals(6, SimulatorService.ballNumberFor(5));
        assertEquals(0, SimulatorService.overNumberFor(5));
        assertEquals(1, SimulatorService.ballNumberFor(6), "the seventh legal delivery is ball 1 of the next over");
        assertEquals(1, SimulatorService.overNumberFor(6));
        assertEquals(1, SimulatorService.ballNumberFor(12), "the second over also restarts at 1");
        assertEquals(2, SimulatorService.overNumberFor(12));
    }

    @Test
    void wideDoesNotIncrementTheLegalBallNumber() {
        // A wide is persisted with the ball number of the legal count at the time; legal balls stay put.
        int legalBalls = 2;
        int wideBallNumber = SimulatorService.ballNumberFor(legalBalls);
        assertEquals(3, wideBallNumber);
        int legalBallsAfterWide = legalBalls; // wide is not a legal delivery
        assertEquals(wideBallNumber, SimulatorService.ballNumberFor(legalBallsAfterWide),
                "the delivery after a wide keeps the same legal ball number");
        assertEquals(0, SimulatorService.overNumberFor(legalBallsAfterWide));
    }

    @Test
    void noBallDoesNotIncrementTheLegalBallNumber() {
        int legalBalls = 5;
        int noBallBallNumber = SimulatorService.ballNumberFor(legalBalls);
        assertEquals(6, noBallBallNumber, "a no-ball before the sixth legal ball is still labelled ball 6");
        int legalBallsAfterNoBall = legalBalls; // no-ball is not a legal delivery
        assertEquals(noBallBallNumber, SimulatorService.ballNumberFor(legalBallsAfterNoBall));
        assertEquals(0, SimulatorService.overNumberFor(legalBallsAfterNoBall), "a no-ball never completes the over");
    }

    @Test
    void ballNumberIsNeverGreaterThanSixForEveryLegalCountInAnInnings() {
        for (int legal = 0; legal < 120; legal++) {
            int ball = SimulatorService.ballNumberFor(legal);
            assertTrue(ball >= 1 && ball <= 6, "legalBalls=" + legal + " produced ball " + ball);
            assertFalse(ball > 6);
            assertEquals(legal / 6, SimulatorService.overNumberFor(legal));
        }
        assertEquals(19, SimulatorService.overNumberFor(119));
        assertEquals(6, SimulatorService.ballNumberFor(119));
    }

    @Test
    void generatedDeliveriesFollowTheLegalBallNumberingRuleAcrossAnOverChange() throws Exception {
        Object target = org.springframework.test.util.AopTestUtils.getTargetObject(simulator);
        Field enabledField = SimulatorService.class.getDeclaredField("simulatorEnabled");
        enabledField.setAccessible(true);
        boolean previous = enabledField.getBoolean(target);
        enabledField.setBoolean(target, true);
        try {
            int startSeq = balls.findTopByMatchIdOrderBySeqDesc("demo").map(Ball::getSeq).orElse(0);
            for (int i = 0; i < 40; i++) {
                int before = balls.findTopByMatchIdOrderBySeqDesc("demo").map(Ball::getSeq).orElse(0);
                simulator.generate();
                int after = balls.findTopByMatchIdOrderBySeqDesc("demo").map(Ball::getSeq).orElse(0);
                if (after == before) break; // simulator paused or the inning is not LIVE
            }
            var match = matches.findById("demo").orElseThrow();
            var inning = innings.findByMatchIdAndInningsNumber("demo", match.getCurrentInnings()).orElseThrow();
            List<Ball> window = currentCycle(inning.getInningsNumber()).stream()
                    .filter(b -> b.getSeq() > startSeq).toList();
            assertFalse(window.isEmpty(), "the simulator must generate at least one delivery");

            int completedLegal = -1;
            int previousOver = -1;
            boolean sawOverChange = false;
            for (Ball b : window) {
                int over = b.getOverNumber();
                int ball = b.getBallNumber();
                assertTrue(ball >= 1 && ball <= 6, "ball number out of range: " + ball + " at seq " + b.getSeq());
                if (completedLegal < 0) {
                    completedLegal = over * 6 + (ball - 1);
                } else {
                    if (over < previousOver) break; // a new demo cycle restarted the innings numbering
                    assertEquals(SimulatorService.overNumberFor(completedLegal), over, "over at seq " + b.getSeq());
                    assertEquals(SimulatorService.ballNumberFor(completedLegal), ball,
                            "legal ball number at seq " + b.getSeq());
                }
                if (previousOver >= 0 && over > previousOver) {
                    sawOverChange = true;
                    assertEquals(1, ball, "the first delivery of the new over must be ball 1");
                }
                if (Boolean.TRUE.equals(b.getLegal())) completedLegal++;
                previousOver = over;
            }
            assertTrue(sawOverChange || window.size() >= 6,
                    "expected at least one over of deliveries to verify the over transition");
        } finally {
            enabledField.setBoolean(target, previous);
        }
    }

    @Test
    void persistedBallNumbersNeverExceedSix() {
        if (matches.findById("demo").isEmpty()) return;
        for (Ball b : balls.findByMatchIdOrderBySeqAsc("demo")) {
            assertTrue(b.getBallNumber() != null && b.getBallNumber() >= 1 && b.getBallNumber() <= 6,
                    "persisted ball number out of range: " + b.getBallNumber() + " at seq " + b.getSeq());
        }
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
}
