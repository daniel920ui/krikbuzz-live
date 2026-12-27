package com.krikbuzz;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.dto.ApiDtos.BallDto;
import com.krikbuzz.entity.Ball;
import com.krikbuzz.entity.Inning;
import com.krikbuzz.entity.Match;
import com.krikbuzz.repository.BallRepository;
import com.krikbuzz.repository.InningRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.service.MatchService;
import com.krikbuzz.websocket.MatchWebSocketHandler;

/**
 * Regression tests for the live batting/bowling scorecard: every batsman and bowler keeps an
 * independent record derived only from persisted deliveries, and the WebSocket replays only
 * deliveries the client has not already counted.
 */
class ScorecardRegressionTests {

    // ---------- helpers ----------

    private static Ball ball(int seq, String batsman, String bowler, int batsmanRuns, int extras,
                             boolean legal, boolean wicket) {
        var b = new Ball();
        b.setSeq(seq);
        b.setBatsman(batsman);
        b.setBowler(bowler);
        b.setBatsmanRuns(batsmanRuns);
        b.setExtras(extras);
        b.setTotalRuns(batsmanRuns + extras);
        b.setLegal(legal);
        b.setWicket(wicket);
        return b;
    }

    private static MatchService serviceWith(List<Ball> deliveries) {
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

        when(matches.findById("demo")).thenReturn(Optional.of(match));
        when(innings.findByMatchIdAndInningsNumber("demo", 1)).thenReturn(Optional.of(inning));
        when(balls.findByMatchIdAndInningInningsNumberOrderBySeqAsc("demo", 1)).thenReturn(deliveries);
        return service;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Object card) {
        return (List<Map<String, Object>>) card;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> rowFor(List<Map<String, Object>> rows, String name) {
        return rows.stream().filter(r -> name.equals(r.get("name"))).findFirst()
                .orElseThrow(() -> new AssertionError("No scorecard row for " + name + " in " + rows));
    }

    // ---------- batting ----------

    @Test
    void everyBatsmanWhoHasBattedIsListedWithHisOwnPreservedStatistics() {
        // R. Sharma faces and is later dismissed, S. Gill is dismissed, the two incoming batsmen
        // keep their own separate records.
        var deliveries = List.of(
                ball(1, "R. Sharma", "P. Cummins", 4, 0, true, false),
                ball(2, "R. Sharma", "P. Cummins", 1, 0, true, false),
                ball(3, "S. Gill", "P. Cummins", 0, 0, true, false),
                ball(4, "S. Gill", "P. Cummins", 0, 0, true, true),   // S. Gill out -> V. Kohli in
                ball(5, "V. Kohli", "P. Cummins", 6, 0, true, false),
                ball(6, "V. Kohli", "P. Cummins", 2, 0, true, false),
                ball(7, "R. Sharma", "P. Cummins", 0, 0, true, true), // R. Sharma out -> S. Iyer in
                ball(8, "S. Iyer", "P. Cummins", 1, 0, true, false));

        var card = serviceWith(deliveries).getScorecard("demo");
        List<Map<String, Object>> batting = rows(card.get("batting"));

        assertEquals(4, batting.size(), "all four batsmen who batted are listed");
        assertEquals(List.of("R. Sharma", "S. Gill", "V. Kohli", "S. Iyer"),
                batting.stream().map(r -> r.get("name")).toList(), "in batting order");

        var sharma = rowFor(batting, "R. Sharma");
        assertEquals(5, sharma.get("runs"), "R. Sharma keeps his 4 + 1 after being dismissed");
        assertEquals(3, sharma.get("balls"));
        assertEquals(1, sharma.get("fours"));
        assertEquals(0, sharma.get("sixes"));
        assertEquals("166.7", sharma.get("strikeRate"));
        assertEquals(true, sharma.get("out"));
        assertEquals("OUT", sharma.get("status"));

        var gill = rowFor(batting, "S. Gill");
        assertEquals(0, gill.get("runs"));
        assertEquals(2, gill.get("balls"), "the dot ball plus the delivery he was dismissed on");
        assertEquals("OUT", gill.get("status"));

        var kohli = rowFor(batting, "V. Kohli");
        assertEquals(8, kohli.get("runs"), "the incoming batsman's runs are his own");
        assertEquals(2, kohli.get("balls"), "the incoming batsman's balls are his own");
        assertEquals(1, kohli.get("sixes"));
        assertEquals("400.0", kohli.get("strikeRate"));
        assertEquals(false, kohli.get("out"));
        assertEquals("BATTING", kohli.get("status"));
        assertEquals(true, kohli.get("striker"), "V. Kohli is on strike after S. Iyer's single");

        var iyer = rowFor(batting, "S. Iyer");
        assertEquals(1, iyer.get("runs"));
        assertEquals(1, iyer.get("balls"));
        assertEquals("BATTING", iyer.get("status"));
        assertEquals(false, iyer.get("striker"));

        assertEquals(14, card.get("totalRuns"));
        assertEquals(2, card.get("wickets"));
        assertEquals(8, card.get("legalBalls"));
        assertEquals("1.2", card.get("overs"));

        // Only one batsman is on strike, and he is not the non-striker.
        var striker = (Map<String, Object>) card.get("striker");
        var nonStriker = (Map<String, Object>) card.get("nonStriker");
        assertEquals("V. Kohli", striker.get("name"));
        assertEquals("S. Iyer", nonStriker.get("name"));
        assertFalse(striker.get("name").equals(nonStriker.get("name")),
                "striker and non-striker must be different batsmen");
        assertEquals("BATTING", striker.get("status"));
    }

    @Test
    void aRepeatedWicketBallForAnAlreadyDismissedBatsmanDoesNotAddASecondWicket() {
        // Legacy persistence repeated the same dismissal: the team total and the card must count
        // the dismissal once, and the batsman's record must not be reopened.
        var deliveries = List.of(
                ball(1, "R. Sharma", "P. Cummins", 0, 0, true, true),
                ball(2, "R. Sharma", "P. Cummins", 0, 0, true, true),
                ball(3, "R. Sharma", "P. Cummins", 0, 0, true, true));

        var card = serviceWith(deliveries).getScorecard("demo");
        assertEquals(1, card.get("wickets"), "a batsman can only be dismissed once");
        List<Map<String, Object>> batting = rows(card.get("batting"));
        var sharma = rowFor(batting, "R. Sharma");
        assertEquals(true, sharma.get("out"));
        assertEquals("OUT", sharma.get("status"));

        var striker = (Map<String, Object>) card.get("striker");
        assertEquals("V. Kohli", striker.get("name"), "the incoming batsman is at the crease");
        assertNotNull(card.get("nonStriker"));
        assertFalse(striker.get("name").equals(((Map<String, Object>) card.get("nonStriker")).get("name")),
                "a dismissed batsman is never brought back as striker or non-striker");
    }

    // ---------- bowling ----------

    @Test
    void everyBowlerKeepsIndependentFiguresAcrossAnOverChange() {
        var deliveries = new ArrayList<Ball>();
        // Over 0 bowled by P. Cummins: 1, 0, 4, 0, 0, 2 = 7 runs, no wicket.
        deliveries.add(ball(1, "R. Sharma", "P. Cummins", 1, 0, true, false));
        deliveries.add(ball(2, "S. Gill", "P. Cummins", 0, 0, true, false));
        deliveries.add(ball(3, "S. Gill", "P. Cummins", 4, 0, true, false));
        deliveries.add(ball(4, "S. Gill", "P. Cummins", 0, 0, true, false));
        deliveries.add(ball(5, "S. Gill", "P. Cummins", 0, 0, true, false));
        deliveries.add(ball(6, "S. Gill", "P. Cummins", 2, 0, true, false));
        // Over 1 bowled by M. Starc: 3, wicket, 6 = 9 runs, 1 wicket.
        deliveries.add(ball(7, "R. Sharma", "M. Starc", 3, 0, true, false));
        deliveries.add(ball(8, "S. Gill", "M. Starc", 0, 0, true, true));
        deliveries.add(ball(9, "V. Kohli", "M. Starc", 6, 0, true, false));

        var card = serviceWith(deliveries).getScorecard("demo");
        List<Map<String, Object>> bowling = rows(card.get("bowling"));

        assertEquals(2, bowling.size(), "both bowlers who have bowled are listed");
        assertEquals(List.of("P. Cummins", "M. Starc"),
                bowling.stream().map(r -> r.get("name")).toList(), "in order of appearance");

        var cummins = rowFor(bowling, "P. Cummins");
        assertEquals("1.0", cummins.get("overs"), "the first bowler's completed over is preserved");
        assertEquals(6, cummins.get("legalBalls"));
        assertEquals(7, cummins.get("runs"));
        assertEquals(0, cummins.get("wickets"), "the next bowler's wicket is not his");
        assertEquals("7.00", cummins.get("economy"));

        var starc = rowFor(bowling, "M. Starc");
        assertEquals("0.3", starc.get("overs"), "the new bowler starts his own over count");
        assertEquals(3, starc.get("legalBalls"));
        assertEquals(9, starc.get("runs"), "the previous bowler's runs do not leak in");
        assertEquals(1, starc.get("wickets"));
        assertEquals("18.00", starc.get("economy"));

        assertEquals(16, card.get("totalRuns"));
        assertEquals(9, card.get("legalBalls"));
        assertEquals("1.3", card.get("overs"));
    }

    @Test
    void aWicketTakenOffAWideOrNoBallIsNotCreditedToTheBowler() {
        var deliveries = List.of(
                ball(1, "R. Sharma", "P. Cummins", 0, 0, true, false),
                ball(2, "R. Sharma", "P. Cummins", 0, 1, false, true),  // no-ball dismissal
                ball(3, "R. Sharma", "P. Cummins", 4, 0, true, false));

        var card = serviceWith(deliveries).getScorecard("demo");
        List<Map<String, Object>> bowling = rows(card.get("bowling"));
        var cummins = rowFor(bowling, "P. Cummins");

        assertEquals(2, cummins.get("legalBalls"), "the no-ball is not a legal delivery");
        assertEquals("0.2", cummins.get("overs"));
        assertEquals(5, cummins.get("runs"), "the no-ball run and the four are both charged to him");
        assertEquals(0, cummins.get("wickets"), "a wicket off a no-ball is not the bowler's");
        assertEquals(1, card.get("wickets"), "the team still loses the wicket");
    }

    // ---------- live updates / WebSocket duplicate protection ----------

    @Test
    void webSocketReplaysOnlyDeliveriesNewerThanTheClientsLastSequence() throws Exception {
        var matches = mock(MatchRepository.class);
        var balls = mock(BallRepository.class);
        var match = new Match();
        match.setId("demo");
        var inning = new Inning();
        inning.setInningsNumber(1);
        var delivery = ball(6, "R. Sharma", "P. Cummins", 4, 0, true, false);
        delivery.setInning(inning);
        delivery.setOverNumber(0);
        delivery.setBallNumber(6);
        delivery.setAiCommentary("Four!");

        when(matches.findById("demo")).thenReturn(Optional.of(match));
        // The client already counted seq 5: only seq 6 is replayed.
        when(balls.replayByMatchAndSequence("demo", 5)).thenReturn(List.of(delivery));
        // A client that is already up to date gets nothing replayed.
        when(balls.replayByMatchAndSequence("demo", 6)).thenReturn(List.of());

        var handler = new MatchWebSocketHandler(balls, matches, new ObjectMapper());

        var upToDate = new FakeSession("ws://localhost/ws?matchId=demo&since=6");
        handler.afterConnectionEstablished(upToDate);
        assertEquals(0, upToDate.messages.size(), "a delivery already counted is never replayed");

        var behind = new FakeSession("ws://localhost/ws?matchId=demo&since=5");
        handler.afterConnectionEstablished(behind);
        assertEquals(1, behind.messages.size(), "exactly the uncounted delivery is replayed");
        assertTrue(behind.messages.get(0).contains("\"seq\":6"));

        // A live broadcast reaches both sessions once; neither sees a delivery twice.
        handler.broadcast("demo", new BallDto(7, "demo", 1, 1, 1, 1, 0, "Single", "FALLBACK",
                true, "S. Gill", "P. Cummins", 1));
        assertEquals(1, upToDate.messages.size(), "the up-to-date client receives only the new delivery");
        assertEquals(2, behind.messages.size(), "the reconnected client receives only the new delivery");
        assertTrue(upToDate.messages.get(0).contains("\"seq\":7"));
        assertTrue(behind.messages.get(1).contains("\"seq\":7"));
    }

    private static final class FakeSession implements org.springframework.web.socket.WebSocketSession {

        final List<String> messages = new ArrayList<>();
        final java.net.URI uri;
        boolean closed;

        FakeSession(String uri) {
            this.uri = java.net.URI.create(uri);
        }

        @Override public String getId() { return "fake"; }
        @Override public org.springframework.http.HttpHeaders getHandshakeHeaders() { return new org.springframework.http.HttpHeaders(); }
        @Override public Map<String, Object> getAttributes() { return new java.util.HashMap<>(); }
        @Override public java.security.Principal getPrincipal() { return null; }
        @Override public java.net.InetSocketAddress getLocalAddress() { return null; }
        @Override public java.net.InetSocketAddress getRemoteAddress() { return null; }
        @Override public String getAcceptedProtocol() { return null; }
        @Override public void setTextMessageSizeLimit(int v) { }
        @Override public int getTextMessageSizeLimit() { return 65536; }
        @Override public void setBinaryMessageSizeLimit(int v) { }
        @Override public int getBinaryMessageSizeLimit() { return 65536; }
        @Override public List<org.springframework.web.socket.WebSocketExtension> getExtensions() { return List.of(); }
        @Override public boolean isOpen() { return !closed; }
        @Override public java.net.URI getUri() { return uri; }

        @Override
        public void sendMessage(org.springframework.web.socket.WebSocketMessage<?> message) {
            messages.add((String) message.getPayload());
        }

        @Override public void close() { closed = true; }
        @Override public void close(org.springframework.web.socket.CloseStatus status) { closed = true; }
    }
}
