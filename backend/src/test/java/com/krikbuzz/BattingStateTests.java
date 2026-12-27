package com.krikbuzz;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

import com.krikbuzz.entity.Ball;
import com.krikbuzz.service.BattingOrder;
import com.krikbuzz.service.BattingState;

/**
 * Unit tests for the cricket strike-rotation reducer that powers the live
 * scoreboard's striker / non-striker display and per-batsman statistics.
 */
class BattingStateTests {

    private static final List<String> ORDER = List.of("A. One", "B. Two", "C. Three", "D. Four", "E. Five", "F. Six");

    private static Ball ball(int seq, String batsman, int batsmanRuns, int extras, boolean legal, boolean wicket) {
        var b = new Ball();
        b.setSeq(seq);
        b.setBatsman(batsman);
        b.setBatsmanRuns(batsmanRuns);
        b.setExtras(extras);
        b.setTotalRuns(batsmanRuns + extras);
        b.setLegal(legal);
        b.setWicket(wicket);
        return b;
    }

    @Test
    void openingPairStartsWithFirstBatsmanOnStrike() {
        var state = BattingState.replay(ORDER, List.of());
        assertEquals("A. One", state.striker());
        assertEquals("B. Two", state.nonStriker());
    }

    @Test
    void tracksRunsBallsFoursSixesAndStrikeRateForBothBatsmen() {
        // Over 0: A. One takes a single (strike to B. Two); B. Two then faces the rest of the over.
        var balls = new ArrayList<Ball>();
        int seq = 1;
        balls.add(ball(seq++, "A. One", 1, 0, true, false)); // single -> strike to B. Two
        balls.add(ball(seq++, "B. Two", 0, 0, true, false));
        balls.add(ball(seq++, "B. Two", 4, 0, true, false)); // boundary
        balls.add(ball(seq++, "B. Two", 0, 0, true, false));
        balls.add(ball(seq++, "B. Two", 6, 0, true, false)); // six -> no rotation (even)
        balls.add(ball(seq++, "B. Two", 2, 0, true, false)); // two -> over ends -> rotate

        var state = BattingState.replay(ORDER, balls);

        // After the over, strike rotates: A. One -> striker, B. Two -> non-striker.
        assertEquals("A. One", state.striker());
        assertEquals("B. Two", state.nonStriker());

        var one = state.batterAt(0); // A. One is index 0
        assertNotNull(one);
        assertEquals("A. One", one.name);
        assertEquals(1, one.runs, "A. One scored 1");
        assertEquals(1, one.balls, "A. One faced 1 legal ball");
        assertEquals(0, one.fours);
        assertEquals(0, one.sixes);
        assertEquals("100.0", String.format(java.util.Locale.ROOT, "%.1f", one.strikeRate()));

        var two = state.batterAt(1);
        assertEquals("B. Two", two.name);
        assertEquals(12, two.runs, "B. Two scored 4 + 6 + 2");
        assertEquals(5, two.balls);
        assertEquals(1, two.fours);
        assertEquals(1, two.sixes);
        assertEquals("240.0", String.format(java.util.Locale.ROOT, "%.1f", two.strikeRate()));
    }

    @Test
    void oddRunsRotateStrikeAndEvenRunsDoNot() {
        // Single: strike moves to B. Two.
        var afterSingle = BattingState.replay(ORDER, List.of(ball(1, "A. One", 1, 0, true, false)));
        assertEquals("B. Two", afterSingle.striker());
        assertEquals("A. One", afterSingle.nonStriker());

        // Two runs: no rotation, A. One stays on strike.
        var afterTwo = BattingState.replay(ORDER, List.of(ball(1, "A. One", 2, 0, true, false)));
        assertEquals("A. One", afterTwo.striker());
        assertEquals("B. Two", afterTwo.nonStriker());
    }

    @Test
    void wicketReplacesOnlyTheDismissedBatsmanWithIncomingBatsman() {
        // A. One on strike, wicket falls -> C. Three comes in to replace A. One; B. Two is untouched.
        var state = BattingState.replay(ORDER, List.of(ball(1, "A. One", 0, 0, true, true)));
        assertEquals("C. Three", state.striker());
        assertEquals("B. Two", state.nonStriker(), "The non-striker must not change on the wicket");
        assertTrue(state.batterAt(0).out);
        assertFalse(state.batterAt(1).out);
        assertEquals("D. Four", state.nextBatsman(), "Next batsman in the order follows the incoming C. Three");

        // The incoming batsman then faces the next ball and accumulates his own stats.
        var next = BattingState.replay(ORDER, List.of(
                ball(1, "A. One", 0, 0, true, true),
                ball(2, "C. Three", 4, 0, true, false)));
        assertEquals("C. Three", next.striker());
        assertEquals(4, next.batterAt(2).runs);
        assertEquals(1, next.batterAt(2).balls);
        assertFalse("A. One".equals(next.nonStriker()), "A dismissed batsman cannot be the non-striker");
        assertEquals("B. Two", next.nonStriker());
    }

    @Test
    void endOfOverRotatesStrikeAfterSixLegalDeliveries() {
        var balls = new ArrayList<Ball>();
        int seq = 1;
        for (int i = 0; i < 6; i++) {
            balls.add(ball(seq++, "A. One", 0, 0, true, false));
        }
        var state = BattingState.replay(ORDER, balls);
        assertEquals("B. Two", state.striker());
        assertEquals("A. One", state.nonStriker());
    }

    @Test
    void illegalDeliveriesDoNotCountAsBallsFacedOrAdvanceTheOver() {
        var balls = List.of(
                ball(1, "A. One", 0, 1, false, false), // wide
                ball(2, "A. One", 0, 1, false, false), // no-ball
                ball(3, "A. One", 0, 0, true, false));
        var state = BattingState.replay(ORDER, balls);
        assertEquals(1, state.batterAt(0).balls, "Only the legal delivery counts as a ball faced");
        assertEquals(1, state.legalBallsInCurrentOver());
        assertEquals("A. One", state.striker());
    }

    @Test
    void statisticsComeOnlyFromPersistedBallsNeverInvented() {
        // A batted twice with 4 and 6; nobody else has stats.
        var balls = List.of(
                ball(1, "A. One", 4, 0, true, false),
                ball(2, "A. One", 6, 0, true, false));
        var state = BattingState.replay(ORDER, balls);
        assertEquals(10, state.batterAt(0).runs);
        assertEquals(0, state.batterAt(1).runs, "B. Two has not faced a ball");
        assertEquals(0, state.batterAt(1).balls);
        assertEquals("0.0", String.format(java.util.Locale.ROOT, "%.1f", state.batterAt(1).strikeRate()));
    }

    @Test
    void strikerAndNonStrikerMapsCarryNameAndStats() {
        var state = BattingState.replay(ORDER, List.of(ball(1, "A. One", 1, 0, true, false)));
        var striker = state.strikerMap();
        var nonStriker = state.nonStrikerMap();
        assertEquals("B. Two", striker.get("name"));
        assertEquals(0, striker.get("balls"));
        assertEquals(true, striker.get("striker"));
        assertEquals("A. One", nonStriker.get("name"));
        assertEquals(1, nonStriker.get("runs"));
        assertEquals(1, nonStriker.get("balls"));
        assertEquals(false, nonStriker.get("striker"));
    }

    @Test
    void teamBattingOrdersAreSharedAndOrdered() {
        var india = BattingOrder.listForTeam("India");
        assertEquals(List.of("R. Sharma", "S. Gill", "V. Kohli", "S. Iyer", "K. Rahul", "H. Pandya"),
                india.subList(0, 6));
        assertEquals(11, india.size(), "A T20 batting order has eleven batsmen");
        assertEquals(11, india.stream().distinct().count(), "No duplicate names in the batting order");

        var australia = BattingOrder.listForTeam("Australia");
        assertEquals(List.of("D. Warner", "T. Head", "M. Marsh", "S. Smith", "G. Maxwell", "M. Wade"),
                australia.subList(0, 6));
        assertEquals(11, australia.size(), "A T20 batting order has eleven batsmen");
        assertEquals(11, australia.stream().distinct().count(), "No duplicate names in the batting order");

        assertEquals(List.of(BattingOrder.FALLBACK), BattingOrder.listForTeam("Unknown Team"));
    }

    @Test
    void strikerAndNonStrikerAreNeverTheSameBatsman() {
        // Wickets fall to the batsman actually on strike; ten wickets exhaust the eleven-man order.
        var order = List.of("One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven");
        var balls = new ArrayList<Ball>();
        int seq = 1;
        for (int i = 0; i < 10; i++) {
            var before = BattingState.replay(order, balls);
            String out = before.striker();
            assertNotNull(out, "A striker is on strike before wicket " + (i + 1));
            balls.add(ball(seq++, out, 0, 0, true, true));
            var state = BattingState.replay(order, balls);
            assertFalse(java.util.Objects.equals(state.striker(), state.nonStriker()),
                    "Striker and non-striker must never be the same batsman after wicket " + (i + 1));
        }
        // The last wicket leaves the striker end vacant instead of copying the survivor into it.
        var afterAllOut = BattingState.replay(order, balls);
        assertEquals(null, afterAllOut.striker(), "The vacated striker end has no batsman once the order is exhausted");
        assertNotNull(afterAllOut.nonStriker(), "The surviving batsman remains at the other end");
        assertFalse(afterAllOut.batterAt(afterAllOut.nonStrikerIndex()).out, "The surviving non-striker is not out");
        assertEquals(1, afterAllOut.batters().stream().filter(b -> !b.out).count(), "Exactly one batsman is not out");
    }

    @Test
    void repeatedWicketBallsForAnAlreadyDismissedBatsmanDoNotConsumeTheOrder() {
        // Legacy cycle (pre-fix): the same batsman's wicket was persisted several times.
        var order = List.of("A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K");
        var balls = List.of(
                ball(1, "A", 0, 0, true, true), // real dismissal: A out, C in
                ball(2, "A", 0, 0, true, true), // legacy repeat
                ball(3, "A", 0, 0, true, true), // legacy repeat
                ball(4, "A", 0, 0, true, true)); // legacy repeat
        var state = BattingState.replay(order, balls);
        assertEquals(1, state.dismissedCount(), "Only the first wicket of a batsman is a dismissal");
        assertEquals("C", state.striker(), "The incoming batsman stays at the crease");
        assertEquals("B", state.nonStriker());
        assertFalse(state.striker().equals(state.nonStriker()));
    }

    @Test
    void dismissedBatsmanIsNeverPutBackAtTheCrease() {
        // Legacy data credited a delivery to a batsman already dismissed: he is not restored as striker.
        var balls = List.of(
                ball(1, "A. One", 0, 0, true, true),   // A. One out, C. Three in
                ball(2, "A. One", 4, 0, true, false)); // legacy delivery credited to the dismissed batsman
        var state = BattingState.replay(ORDER, balls);
        assertEquals(4, state.batterAt(0).runs, "Persisted runs still belong to the credited batsman");
        assertEquals("C. Three", state.striker(), "A dismissed batsman never returns to the crease");
        assertEquals("B. Two", state.nonStriker());
    }
}
