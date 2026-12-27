package com.krikbuzz.service;

import java.util.List;
import java.util.Map;

/**
 * Batting orders for the demo teams, shared by the simulator and the scorecard API.
 *
 * <p>Each side lists a full eleven (batting order positions 1-11) so the demo innings can
 * legally reach ten wickets without the order running out. The fallback order for an unknown
 * team is a single batsman.
 */
public final class BattingOrder {
    private static final Map<String, String[]> BATSMEN = Map.of(
            "India", new String[]{
                    "R. Sharma", "S. Gill", "V. Kohli", "S. Iyer", "K. Rahul",
                    "H. Pandya", "R. Pant", "R. Jadeja", "K. Yadav", "J. Bumrah", "M. Shami"},
            "Australia", new String[]{
                    "D. Warner", "T. Head", "M. Marsh", "S. Smith", "G. Maxwell",
                    "M. Wade", "M. Stoinis", "P. Cummins", "M. Starc", "A. Zampa", "J. Hazlewood"});
    public static final String FALLBACK = "R. Sharma";

    private BattingOrder() {}

    public static String[] forTeam(String team) {
        if (team == null) return new String[]{FALLBACK};
        return BATSMEN.getOrDefault(team, new String[]{FALLBACK});
    }

    public static List<String> listForTeam(String team) {
        return List.of(forTeam(team));
    }
}
