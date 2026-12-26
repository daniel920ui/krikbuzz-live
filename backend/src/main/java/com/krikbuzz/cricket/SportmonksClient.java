package com.krikbuzz.cricket;

import com.fasterxml.jackson.databind.JsonNode;
import com.krikbuzz.exception.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import static com.krikbuzz.cricket.RealMatchDtos.*;

@Component
class SportmonksClient {

    private static final String SUMMARY = "localteam,visitorteam,runs";
    private static final String DETAILS = SUMMARY + ",batting,bowling,balls,lineup,venue";
    private final SportmonksMapper mapper = new SportmonksMapper();
    private final WebClient http;
    private final String token;
    private final Clock clock;
    private final ArrayDeque<Instant> requests = new ArrayDeque<>();
    private Instant cooldown = Instant.MIN;

    @Autowired
    SportmonksClient(@Value("${SPORTMONKS_API_TOKEN:}") String token) {
        this(WebClient.builder().baseUrl("https://cricket.sportmonks.com/api/v2.0")
                .codecs(c -> c.defaultCodecs().maxInMemorySize(4 * 1024 * 1024)).build(), token, Clock.systemUTC());
    }

    SportmonksClient(WebClient http, String token, Clock clock) {
        this.http = http;
        this.token = token;
        this.clock = clock;
    }

    boolean configured() {
        return !token.isBlank();
    }

    List<Summary> live() {
        return summaries(get("/livescores", SUMMARY, null, 0));
    }

    List<Summary> fixtures() {
        LocalDate today = LocalDate.now(clock);
        String range = today.minusDays(7) + "," + today.plusDays(7);
        var matches = new LinkedHashMap<String, Summary>();
        // Follow the documented page parameter; cap work on broad plans.
        for (int page = 1; page <= 4; page++) {
            var rows = summaries(get("/fixtures", SUMMARY, range, page));
            int previousSize = matches.size();
            rows.forEach(m -> matches.put(m.id(), m));
            if (rows.isEmpty() || previousSize == matches.size()) {
                break;
            }
        }
        return List.copyOf(matches.values());
    }

    Details details(long id) {
        try {
            Details result = mapper.details(get("/fixtures/" + id, DETAILS, null, 0));
            if (!result.match().id().equals(Long.toString(id))) {
                throw invalid();
            }
            return result;
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            throw invalid();
        }
    }

    private List<Summary> summaries(JsonNode data) {
        if (!data.isArray()) throw invalid();
        var matches = new LinkedHashMap<String, Summary>();
        for (JsonNode row : data) {
            try {
                Summary match = mapper.summary(row);
                matches.put(match.id(), match);
            } catch (RuntimeException invalidFixture) {
                // Isolate a bad fixture instead of hiding a whole day's coverage.
                if (data.size() == 1) throw invalid();
            }
        }
        return List.copyOf(matches.values());
    }

    private JsonNode get(String path, String include, String range, int page) {
        reserveRequest();
        AtomicReference<ApiException> failure = new AtomicReference<>();
        try {
            JsonNode result = http.get().uri(builder -> {
                builder.path(path).queryParam("api_token", "{token}").queryParam("include", include);
                if (range != null) {
                    builder.queryParam("filter[starts_between]", range).queryParam("sort", "starting_at");
                }
                if (page > 0) {
                    builder.queryParam("page", page);
                }
                return builder.build(java.util.Map.of("token", token));
            }).exchangeToMono(response -> {
                int status = response.statusCode().value();
                if (status == 429) {
                    backOff(response.headers().asHttpHeaders().getFirst("Retry-After"));
                    failure.set(limited());
                    return response.releaseBody().then(Mono.empty());
                }
                if (status == 404 && path.startsWith("/fixtures/")) {
                    failure.set(new ApiException(404, "Real match not found"));
                    return response.releaseBody().then(Mono.empty());
                }
                if (status / 100 != 2) {
                    failure.set(new ApiException(502, "Cricket provider is unavailable"));
                    return response.releaseBody().then(Mono.empty());
                }
                return response.bodyToMono(JsonNode.class);
            }).block(Duration.ofSeconds(5));
            if (failure.get() != null) throw failure.get();
            if (result == null || !result.hasNonNull("data")) throw invalid();
            return result.get("data");
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            // Never forward provider URLs, bodies, or credentials as application errors.
            throw new ApiException(502, "Cricket provider timed out or returned an invalid response");
        }
    }

    private synchronized void reserveRequest() {
        if (!configured()) {
            throw new ApiException(503, "Real cricket feed is not configured");
        }
        Instant now = clock.instant();
        if (now.isBefore(cooldown)) {
            throw limited();
        }
        while (!requests.isEmpty() && !requests.peek().isAfter(now.minusSeconds(3600))) {
            requests.remove();
        }
        if (requests.size() >= 1200) {
            throw limited();
        }
        requests.add(now);
    }

    private synchronized void backOff(String retryAfter) {
        Instant now = clock.instant();
        Instant until = now.plusSeconds(60);
        if (retryAfter != null) {
            try {
                until = now.plusSeconds(Math.max(60, Long.parseLong(retryAfter)));
            } catch (RuntimeException ignored) {
                try {
                    Instant date = ZonedDateTime.parse(retryAfter, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                    if (date.isAfter(until)) {
                        until = date;
                    }
                } catch (RuntimeException invalidHeader) {
                    /* use default */ }
            }
        }
        if (until.isAfter(cooldown)) {
            cooldown = until;
        }
    }

    private static ApiException invalid() {
        return new ApiException(502, "Cricket provider returned invalid match data");
    }

    private static ApiException limited() {
        return new ApiException(503, "Cricket provider is rate limited. Try again later.");
    }
}
