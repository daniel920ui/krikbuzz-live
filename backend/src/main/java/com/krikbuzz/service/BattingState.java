package com.krikbuzz.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.krikbuzz.entity.Ball;

/**
 * Pure, side-effect-free derivation of the live batting state (striker,
 * non-striker and per-batsman statistics) from the persisted delivery sequence.
 *
 * <p>
 * The reducer walks the deliveries of a single innings cycle in order and
 * applies cricket strike rules:
 * <ul>
 * <li>The two batsmen at the crease are the opening pair, then any replacement
 * batsman.</li>
 * <li>Odd batsman runs swap the strike (runs are completed before a run-out
 * style wicket).</li>
 * <li>A completed over (odd number of legal deliveries in it) swaps the
 * strike.</li>
 * <li>A wicket replaces only the dismissed batsman with the next batsman in the
 * order.</li>
 * </ul>
 *
 * <p>
 * The reducer is the single source of truth used by both the simulator (to
 * attribute each new delivery to the batsman actually on strike) and the
 * scorecard API. It never invents statistics: every number comes from persisted
 * balls.
 */
public final class BattingState {

    /**
     * One recognised batter in the card.
     */
    public static final class Batter {

        public final String name;
        public int runs;
        public int balls;
        public int fours;
        public int sixes;
        public boolean out;
        /** True once at least one persisted delivery of the cycle has been credited to this batter. */
        public boolean batted;

        Batter(String name) {
            this.name = name;
        }

        public double strikeRate() {
            return balls == 0 ? 0.0 : runs * 100.0 / balls;
        }
    }

    private final List<String> order;
    private final Map<String, Integer> index;
    private final List<Batter> batters = new ArrayList<>();
    private int strikerIdx = 0;
    private int nonStrikerIdx = 1;
    private int legalInOver = 0;
    private int dismissedCount = 0;
    private int nextBatsman = 2;

    private BattingState(List<String> order) {
        this.order = new ArrayList<>(order);
        this.index = new LinkedHashMap<>();
        for (int i = 0; i < this.order.size(); i++) {
            String name = this.order.get(i);
            this.index.put(name, i);
            this.batters.add(new Batter(name));
        }
    }

    /**
     * Replays {@code balls} (already scoped to the current innings cycle and
     * ordered by seq) against the supplied batting order.
     */
    public static BattingState replay(List<String> battingOrder, List<Ball> balls) {
        var state = new BattingState(battingOrder == null ? List.of() : battingOrder);
        for (Ball b : balls) {
            state.apply(b);
        }
        return state;
    }

    private void apply(Ball b) {
        String batter = b.getBatsman();
        if (batter == null || batter.isBlank()) {
            return;
        }
        // A batter that is not in the known order (e.g. legacy data) still appears in the card.
        if (!index.containsKey(batter)) {
            order.add(batter);
            index.put(batter, order.size() - 1);
            batters.add(new Batter(batter));
        }
        int batterIdx = index.get(batter);
        Batter st = batter(batter);

        // Statistics always come from the persisted delivery itself: never invent a number.
        int br = b.getBatsmanRuns() == null ? 0 : b.getBatsmanRuns();
        boolean legal = !Boolean.FALSE.equals(b.getLegal());
        boolean wicket = Boolean.TRUE.equals(b.getWicket());
        st.batted = true;
        st.runs += br;
        if (legal) st.balls++;
        if (br == 4) st.fours++;
        if (br == 6) st.sixes++;

        // Strike markers follow cricket rules. If the persisted batter is not one of the two at
        // the crease (legacy cycles credited a single batsman), resync the striker to them so
        // the markers stay meaningful and never drift out of range. A batsman who is already
        // dismissed is never put back at the crease.
        if (batterIdx != strikerIdx && batterIdx != nonStrikerIdx && !st.out) {
            strikerIdx = batterIdx;
        }
        boolean onStrike = batterIdx == strikerIdx;
        // Only a batsman who is still in can be dismissed: legacy cycles repeated wicket balls
        // for an already dismissed batsman, and those must not consume the rest of the order.
        boolean dismissal = wicket && !st.out;

        if (dismissal) {
            st.out = true;
            dismissedCount++;
            // Only the dismissed batsman is replaced: the incoming batsman takes the vacated end.
            // When the order is exhausted the vacated end stays vacant (-1) so the two crease
            // positions can never collapse onto the same batsman.
            int incoming = takeNextBatsman();
            if (onStrike) {
                strikerIdx = incoming;
            } else {
                nonStrikerIdx = incoming;
            }
            if (legal) legalInOver++;
        } else {
            // Odd runs rotate the strike (only when both ends are occupied).
            if (onStrike && (br % 2 == 1)) {
                swapStrike();
            }
            if (legal) legalInOver++;
        }

        if (legal && legalInOver == 6) {
            legalInOver = 0;
            // End of over: strike rotates (a lone batsman keeps the strike).
            swapStrike();
        }
    }

    private void swapStrike() {
        if (strikerIdx < 0 || nonStrikerIdx < 0) {
            return;
        }
        int tmp = strikerIdx;
        strikerIdx = nonStrikerIdx;
        nonStrikerIdx = tmp;
    }

    private int takeNextBatsman() {
        while (nextBatsman < order.size()) {
            int idx = nextBatsman++;
            // Skip any batsman already at the crease (defensive).
            if (idx != strikerIdx && idx != nonStrikerIdx) {
                return idx;
            }
        }
        return -1;
    }

    private Batter batter(String name) {
        int i = index.get(name);
        while (batters.size() <= i) {
            int k = batters.size();
            batters.add(new Batter(order.get(k)));
        }
        return batters.get(i);
    }

    // ---- accessors ----
    public String striker() {
        return nameAt(strikerIdx);
    }

    /**
     * Dismissal status of the batter at {@code idx}:
     * <ul>
     * <li>{@code OUT} once dismissed (the record is kept, never cleared or re-entered),</li>
     * <li>{@code BATTING} while at the crease with the innings still running,</li>
     * <li>{@code NOT OUT} otherwise (survived the innings without being dismissed).</li>
     * </ul>
     */
    public String statusOf(int idx) {
        Batter b = batterAt(idx);
        if (b == null) return null;
        if (b.out) return "OUT";
        boolean atCrease = idx == strikerIdx || idx == nonStrikerIdx;
        // Once an end is vacant the batting order is exhausted and the innings is over, so the
        // surviving batter is a not-out batter rather than a batter still at the crease.
        if (atCrease && strikerIdx >= 0 && nonStrikerIdx >= 0) return "BATTING";
        return "NOT OUT";
    }

    public String nonStriker() {
        return nameAt(nonStrikerIdx);
    }

    public int strikerIndex() {
        return strikerIdx;
    }

    public int nonStrikerIndex() {
        return nonStrikerIdx;
    }

    public String nameAt(int idx) {
        if (idx < 0 || idx >= order.size()) {
            return null;
        }
        return order.get(idx);
    }

    /**
     * All batters who have appeared (opening pair + replacements + legacy
     * credited batters).
     */
    public List<Batter> batters() {
        return List.copyOf(batters);
    }

    public Batter batterAt(int idx) {
        if (idx < 0 || idx >= batters.size()) {
            return null;
        }
        return batters.get(idx);
    }

    /**
     * The next batsman to come in after a wicket (by order position), or null
     * if exhausted.
     */
    public String nextBatsman() {
        return nameAt(nextBatsman);
    }

    public int dismissedCount() {
        return dismissedCount;
    }

    public int legalBallsInCurrentOver() {
        return legalInOver;
    }

    public int nextBatsmanIndex() {
        return nextBatsman;
    }

    // ---- serialisation helpers ----
    public Map<String, Object> strikerMap() {
        return statsMap(strikerIdx, true);
    }

    public Map<String, Object> nonStrikerMap() {
        return statsMap(nonStrikerIdx, false);
    }

    private Map<String, Object> statsMap(int idx, boolean isStriker) {
        var row = new LinkedHashMap<String, Object>();
        String name = nameAt(idx);
        if (name == null) {
            row.put("name", null);
            row.put("runs", 0);
            row.put("balls", 0);
            row.put("fours", 0);
            row.put("sixes", 0);
            row.put("strikeRate", "0.0");
            row.put("striker", false);
            row.put("out", false);
            row.put("status", null);
            return row;
        }
        Batter b = batter(name);
        row.put("name", b.name);
        row.put("runs", b.runs);
        row.put("balls", b.balls);
        row.put("fours", b.fours);
        row.put("sixes", b.sixes);
        row.put("strikeRate", String.format(java.util.Locale.ROOT, "%.1f", b.strikeRate()));
        row.put("striker", isStriker);
        row.put("out", b.out);
        row.put("status", statusOf(idx));
        return row;
    }
}
