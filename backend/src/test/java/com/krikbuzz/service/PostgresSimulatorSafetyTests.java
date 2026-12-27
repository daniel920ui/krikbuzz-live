package com.krikbuzz.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.io.InputStream;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.krikbuzz.repository.BallRepository;
import com.krikbuzz.repository.InningRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.websocket.MatchWebSocketHandler;

class PostgresSimulatorSafetyTests {

    @Test
    void postgresProfileDisablesSimulatorByDefault() throws Exception {
        var properties = new Properties();
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("application-postgres.properties")) {
            assertNotNull(input, "PostgreSQL profile properties must be available on the test classpath");
            properties.load(input);
        }

        assertEquals("false", properties.getProperty("app.simulator.enabled"));
    }

    @Test
    void disabledSimulatorCannotSeedOrChangeMatchAndInningRecords() {
        var matches = mock(MatchRepository.class);
        var innings = mock(InningRepository.class);
        var balls = mock(BallRepository.class);
        var socket = mock(MatchWebSocketHandler.class);
        var ai = mock(AiService.class);
        var predictions = mock(PredictionService.class);
        var events = mock(org.springframework.context.ApplicationEventPublisher.class);
        var transactionManager = mock(org.springframework.transaction.PlatformTransactionManager.class);
        var simulator = new SimulatorService(matches, innings, balls, socket, ai, predictions, events, transactionManager);
        ReflectionTestUtils.setField(simulator, "simulatorEnabled", false);

        simulator.run(null);
        simulator.seed();
        simulator.generate();
        simulator.tick();

        verifyNoInteractions(matches, innings, balls, socket, ai, predictions, events, transactionManager);
    }
}
