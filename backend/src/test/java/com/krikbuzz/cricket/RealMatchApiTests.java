package com.krikbuzz.cricket;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import static org.mockito.Mockito.when;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.krikbuzz.cricket.RealMatchDtos.Details;
import com.krikbuzz.cricket.RealMatchDtos.Innings;
import com.krikbuzz.cricket.RealMatchDtos.Mode;
import com.krikbuzz.cricket.RealMatchDtos.Snapshot;
import com.krikbuzz.cricket.RealMatchDtos.State;
import com.krikbuzz.cricket.RealMatchDtos.Summary;
import com.krikbuzz.cricket.RealMatchDtos.Team;
import com.krikbuzz.exception.ApiException;

@SpringBootTest(properties = "SPORTMONKS_API_TOKEN=")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RealMatchApiTests {

    @Autowired
    MockMvc http;
    @MockitoBean
    RealMatches matches;

    @Test
    void realListAndDetailArePublicAndInvalidIdIsRejected() throws Exception {
        var team = new Team(1, "England", "ENG", null);
        var another = new Team(2, "New Zealand", "NZ", null);
        var summary = new Summary("67365", Mode.REAL_MATCH, "SPORTMONKS", team, another,
                Instant.parse("2026-06-25T10:00:00Z"), "T20", "1st Innings", State.LIVE, null,
                List.of(new Innings(1, 1, 43, 2, "6.0")));
        when(matches.all()).thenReturn(List.of(new Snapshot<>(summary, Instant.parse("2026-06-25T10:10:00Z"), false)));
        when(matches.details(67365)).thenReturn(new Snapshot<>(new Details(summary, "Trent Bridge", List.of(), List.of(), List.of()), Instant.parse("2026-06-25T10:10:00Z"), false));
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/cricket/matches"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[0].data.mode").value("REAL_MATCH"));
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/cricket/matches/67365"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/cricket/matches/0"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
        when(matches.all()).thenThrow(new ApiException(503, "Real cricket feed is not configured"));
        http.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/cricket/matches"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isServiceUnavailable());
    }
}
