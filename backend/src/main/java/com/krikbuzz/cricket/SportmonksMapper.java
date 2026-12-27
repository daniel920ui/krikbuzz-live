package com.krikbuzz.cricket;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import static com.krikbuzz.cricket.RealMatchDtos.*;

final class SportmonksMapper {

    static final String PROVIDER = "SPORTMONKS";

    Summary summary(JsonNode node) {
        long id = id(node, "id");
        String status = required(node, "status");
        Team home = team(node.path("localteam"));
        Team away = team(node.path("visitorteam"));
        List<Innings> innings = rows(node, "runs").map(r -> new Innings(id(r, "team_id"), integer(r, "inning"),
                integer(r, "score"), integer(r, "wickets"), number(r, "overs"))).toList();
        return new Summary(Long.toString(id), Mode.REAL_MATCH, PROVIDER, home, away,
                Instant.parse(required(node, "starting_at")), text(node, "type"), status, state(status, node.path("live")),
                text(node, "note"), innings);
    }

    Details details(JsonNode node) {
        Map<Long, String> players = new HashMap<>();
        rows(node, "lineup").forEach(player -> {
            String name = text(player, "fullname");
            if (name != null && player.path("id").isIntegralNumber()) {
                players.put(player.path("id").longValue(), name);
            }
        });
        return new Details(summary(node), text(node.path("venue"), "name"),
                rows(node, "batting").map(r -> new Batter(player(players, r, "player_id"), integer(r, "score"),
                        integer(r, "ball"), integer(r, "four_x"), integer(r, "six_x"))).toList(),
                rows(node, "bowling").map(r -> new Bowler(player(players, r, "player_id"), number(r, "overs"),
                        integer(r, "runs"), integer(r, "wickets"))).toList(),
                rows(node, "balls").map(r -> {
                    JsonNode score = r.path("score");
                    return new Delivery(number(r, "ball"), player(players, r, "bowler_id"), player(players, r, "batsman_id"),
                            text(score, "name"), integer(score, "runs"),
                            score.path("is_wicket").isBoolean() ? score.path("is_wicket").booleanValue() : null);
                }).toList());
    }

    private Team team(JsonNode node) {
        String logo = text(node, "image_path");
        if (logo != null && !logo.startsWith("https://cdn.sportmonks.com/")) {
            logo = null;
        }
        return new Team(id(node, "id"), required(node, "name"), text(node, "code"), logo);
    }

    private State state(String status, JsonNode live) {
        return switch (status) {
            case "Finished", "Aban.", "Cancl." ->
                State.COMPLETED;
            case "NS", "Postp.", "Delayed" ->
                State.UPCOMING;
            case "1st Innings", "2nd Innings", "3rd Innings", "4th Innings", "Innings Break", "Stump Day 1", "Stump Day 2", "Stump Day 3", "Stump Day 4", "Tea Break", "Lunch", "Dinner", "Int." ->
                State.LIVE;
            default ->
                live.asBoolean(false) ? State.LIVE : State.UNKNOWN;
        };
    }

    private static Stream<JsonNode> rows(JsonNode node, String field) {
        JsonNode array = node.path(field);
        if (array.isMissingNode() || array.isNull()) {
            return Stream.empty();
        }
        if (!array.isArray()) {
            throw new IllegalArgumentException("Invalid provider collection");
        }
        return StreamSupport.stream(array.spliterator(), false);
    }

    private static String player(Map<Long, String> players, JsonNode row, String field) {
        JsonNode id = row.path(field);
        return id.isIntegralNumber() ? players.getOrDefault(id.longValue(), "Player #" + id.asText()) : null;
    }

    private static long id(JsonNode node, String field) {
        JsonNode n = node.path(field);
        if (!n.isIntegralNumber() || !n.canConvertToLong() || n.longValue() <= 0) {
            throw new IllegalArgumentException("Invalid provider ID");
        }
        return n.longValue();
    }

    private static Integer integer(JsonNode node, String field) {
        JsonNode n = node.path(field);
        return n.isIntegralNumber() && n.canConvertToInt() ? n.intValue() : null;
    }

    private static String number(JsonNode node, String field) {
        JsonNode n = node.path(field);
        return n.isNumber() ? n.asText() : null;
    }

    private static String text(JsonNode node, String field) {
        JsonNode n = node.path(field);
        return n.isTextual() && !n.textValue().isBlank() ? n.textValue() : null;
    }

    private static String required(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null) {
            throw new IllegalArgumentException("Invalid provider fixture");
        }
        return value;
    }
}
