package com.krikbuzz;

import com.krikbuzz.service.MatchService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OversFormattingTests {
    @Test
    void formatsLegalDeliveriesAsCricketOvers(){
        assertEquals("1.0", MatchService.formatOvers(6));
        assertEquals("1.4", MatchService.formatOvers(10));
        assertEquals("15.4", MatchService.formatOvers(94));
        assertEquals("20.0", MatchService.formatOvers(120));
        assertEquals("0.0", MatchService.formatOvers(0));
    }
}
