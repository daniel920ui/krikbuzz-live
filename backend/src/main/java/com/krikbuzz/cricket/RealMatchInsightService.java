package com.krikbuzz.cricket;

import com.krikbuzz.cricket.RealMatchDtos.Details;
import com.krikbuzz.cricket.RealMatchDtos.Innings;
import com.krikbuzz.cricket.RealMatchDtos.Insight;
import com.krikbuzz.cricket.RealMatchDtos.Snapshot;
import com.krikbuzz.service.AiService;
import org.springframework.stereotype.Service;

@Service
public class RealMatchInsightService {

    private final AiService ai;

    public RealMatchInsightService(AiService ai) {
        this.ai = ai;
    }

    /**
     * Explanations may be generated; only the input and result are persisted as
     * an insight.
     */
    public Insight explain(Snapshot<Details> snapshot) {
        if (snapshot == null || snapshot.data() == null) {
            throw new IllegalArgumentException("A verified match is required");
        }
        Details details = snapshot.data();
        StringBuilder facts = new StringBuilder();
        facts.append("State: ").append(details.match().state())
                .append("; Status: ").append(details.match().status()).append("; Teams: ")
                .append(details.match().home().name()).append(" vs ").append(details.match().away().name()).append("; ");
        int total = 0;
        for (Innings innings : details.match().innings()) {
            var team = java.util.stream.Stream.of(details.match().home(), details.match().away())
                    .filter(item -> item.id() == innings.teamId()).findFirst().orElse(null);
            facts.append(team != null ? team.name() : "Unmapped team, ID " + innings.teamId())
                    .append(" innings ").append(innings.number()).append(": ")
                    .append(innings.runs() == null ? "not provided" : innings.runs())
                    .append('/').append(innings.wickets() == null ? "not provided" : innings.wickets())
                    .append(" in ").append(innings.overs() == null ? "not provided" : innings.overs())
                    .append(" overs; ");
            if (innings.runs() != null) total += innings.runs();
        }
        if (details.venue() != null) {
            facts.append("Venue: ").append(details.venue()).append("; ");
        }
        if (!details.batting().isEmpty()) {
            facts.append("Batting: ").append(details.batting()).append("; ");
        }
        if (!details.bowling().isEmpty()) {
            facts.append("Bowling: ").append(details.bowling()).append("; ");
        }
        String prompt = "Explain the current match situation for a cricket fan in two concise sentences, using only these verified "
                + "provider facts. Do not add, predict or recalculate any scores. " + facts;
        String answer = ai.generateRealMatchInsight(prompt);
        if (answer != null && !answer.isBlank()) {
            return new Insight(answer.trim(), "GEMINI", snapshot.syncedAt());
        }
        String status = details.match().note() != null ? details.match().note() : "No provider note available.";
        String inningsSummary = details.match().innings().isEmpty()
                ? "No innings totals are available."
                : "The provider lists " + details.match().innings().size() + " innings, " + total + " total runs across those innings.";
        return new Insight("Verified provider status: " + status + " " + inningsSummary,
                "PROVIDER_FACTS_ONLY", snapshot.syncedAt());
    }
}
