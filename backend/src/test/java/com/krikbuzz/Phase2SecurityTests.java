package com.krikbuzz;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.Base64;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.ui.DefaultLoginPageGeneratingFilter;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.reactive.function.client.WebClient;

import com.krikbuzz.entity.ChatMessage;
import com.krikbuzz.entity.Match;
import com.krikbuzz.entity.Role;
import com.krikbuzz.entity.User;
import com.krikbuzz.repository.UserRepository;
import com.krikbuzz.exception.ApiException;
import com.krikbuzz.repository.BallRepository;
import com.krikbuzz.repository.ChatMessageRepository;
import com.krikbuzz.repository.InningRepository;
import com.krikbuzz.repository.MatchRepository;
import com.krikbuzz.service.AiService;
import com.krikbuzz.service.AiService.ModerationResult;
import com.krikbuzz.service.AuthService;
import com.krikbuzz.service.ChatService;
import com.krikbuzz.security.JwtService;
import com.krikbuzz.websocket.MatchWebSocketHandler;

import reactor.core.publisher.Mono;

@SpringBootTest(properties = {"SPORTMONKS_API_TOKEN=", "app.simulator.enabled=false"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase2SecurityTests {

    @Autowired MockMvc http;
    @Autowired AuthService auth;
    @Autowired JwtService jwt;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired FilterChainProxy securityFilterChain;
    @Autowired ApplicationContext applicationContext;
    @Value("${app.jwt.secret}") String jwtSecret;

    @Test
    void databaseBackedSignupLoginReturnsJwtAcceptedByJwtFilter() throws Exception {
        String email = "jwt-fan-" + System.nanoTime() + "@krikbuzz.test";
        String password = "TestPassword123";

        var signup = auth.signup(new com.krikbuzz.dto.AuthDtos.SignupRequest("JWT Fan", email, password));
        var storedUser = users.findByEmailIgnoreCase(email).orElseThrow();
        assertFalse(password.equals(storedUser.getPasswordHash()), "password must be persisted as a hash");

        var login = auth.login(new com.krikbuzz.dto.AuthDtos.LoginRequest(email, password));
        assertEquals(email, jwt.parse(login.token()).getSubject());
        assertEquals("FAN", jwt.parse(login.token()).get("role", String.class));
        assertEquals(signup.user().id(), login.user().id());

        http.perform(MockMvcRequestBuilders.get("/api/profile")
                        .header("Authorization", "Bearer " + login.token()))
                .andExpect(MockMvcResultMatchers.status().isOk())
                .andExpect(MockMvcResultMatchers.jsonPath("$.email").value(email))
                .andExpect(MockMvcResultMatchers.jsonPath("$.role").value("FAN"));
    }

    @Test
    void invalidAndExpiredJwtTokensCannotAuthenticate() throws Exception {
        String email = "jwt-expiry-" + System.nanoTime() + "@krikbuzz.test";
        var signup = auth.signup(new com.krikbuzz.dto.AuthDtos.SignupRequest("JWT Expiry", email, "TestPassword123"));
        String invalidToken = signup.token() + "invalid";
        String expiredToken = new JwtService(jwtSecret, -1000L).generate(email, "FAN");

        http.perform(MockMvcRequestBuilders.get("/api/profile")
                        .header("Authorization", "Bearer " + invalidToken))
                .andExpect(MockMvcResultMatchers.status().isUnauthorized());
        http.perform(MockMvcRequestBuilders.get("/api/profile")
                        .header("Authorization", "Bearer " + expiredToken))
                .andExpect(MockMvcResultMatchers.status().isUnauthorized());
    }

    @Test
    void jwtAuthenticatedFanIsDeniedAndJwtAuthenticatedAdminIsAllowed() throws Exception {
        String fanEmail = "jwt-role-fan-" + System.nanoTime() + "@krikbuzz.test";
        var fan = auth.signup(new com.krikbuzz.dto.AuthDtos.SignupRequest("JWT Fan", fanEmail, "TestPassword123"));

        String adminEmail = "jwt-role-admin-" + System.nanoTime() + "@krikbuzz.test";
        var admin = new User();
        admin.setName("JWT Admin");
        admin.setEmail(adminEmail);
        admin.setPasswordHash(passwordEncoder.encode("TestPassword123"));
        admin.setRole(Role.ADMIN);
        users.saveAndFlush(admin);
        String adminToken = jwt.generate(adminEmail, "ADMIN");

        http.perform(MockMvcRequestBuilders.get("/api/diagnostics/gemini")
                        .header("Authorization", "Bearer " + fan.token()))
                .andExpect(MockMvcResultMatchers.status().isForbidden());
        http.perform(MockMvcRequestBuilders.get("/api/diagnostics/gemini")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(MockMvcResultMatchers.status().isOk());
    }

    @Test
    void generatedInMemoryUserHasNoHttpBasicOrFormLoginFilterPath() throws Exception {
        assertTrue(!applicationContext.getBeansOfType(InMemoryUserDetailsManager.class).isEmpty(),
                "Spring Boot generated in-memory user should be present for this regression check");
        var filters = securityFilterChain.getFilters("/api/diagnostics/gemini");
        assertFalse(filters.stream().anyMatch(BasicAuthenticationFilter.class::isInstance));
        assertFalse(filters.stream().anyMatch(UsernamePasswordAuthenticationFilter.class::isInstance));
        assertFalse(filters.stream().anyMatch(DefaultLoginPageGeneratingFilter.class::isInstance));

        String arbitraryBasic = Base64.getEncoder().encodeToString("user:any-password".getBytes(StandardCharsets.UTF_8));
        http.perform(MockMvcRequestBuilders.get("/api/diagnostics/gemini")
                        .header("Authorization", "Basic " + arbitraryBasic))
                .andExpect(MockMvcResultMatchers.status().isUnauthorized());
        http.perform(MockMvcRequestBuilders.post("/login").param("username", "user").param("password", "any-password"))
                .andExpect(MockMvcResultMatchers.status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "FAN")
    void fanCannotAccessAnyAdminEndpoint() throws Exception {
        http.perform(MockMvcRequestBuilders.get("/api/matches/demo/simulate"))
                .andExpect(MockMvcResultMatchers.status().isForbidden());
        http.perform(MockMvcRequestBuilders.post("/api/matches/demo/simulate"))
                .andExpect(MockMvcResultMatchers.status().isForbidden());
        http.perform(MockMvcRequestBuilders.post("/api/matches/demo/simulate/start"))
                .andExpect(MockMvcResultMatchers.status().isForbidden());
        http.perform(MockMvcRequestBuilders.post("/api/matches/demo/simulate/stop"))
                .andExpect(MockMvcResultMatchers.status().isForbidden());
        http.perform(MockMvcRequestBuilders.get("/api/diagnostics/gemini"))
                .andExpect(MockMvcResultMatchers.status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanAccessAuthorizedAdminEndpoints() throws Exception {
        http.perform(MockMvcRequestBuilders.get("/api/matches/demo/simulate"))
                .andExpect(MockMvcResultMatchers.status().isOk());
        http.perform(MockMvcRequestBuilders.get("/api/diagnostics/gemini"))
                .andExpect(MockMvcResultMatchers.status().isOk());
    }

    @Test
    void anonymousCannotAccessAdminEndpoints() throws Exception {
        http.perform(MockMvcRequestBuilders.get("/api/matches/demo/simulate"))
                .andExpect(MockMvcResultMatchers.status().isUnauthorized());
        http.perform(MockMvcRequestBuilders.post("/api/matches/demo/simulate"))
                .andExpect(MockMvcResultMatchers.status().isUnauthorized());
        http.perform(MockMvcRequestBuilders.get("/api/diagnostics/gemini"))
                .andExpect(MockMvcResultMatchers.status().isUnauthorized());
    }

    @Test
    void concurrentChatSubmissionsCannotBypassRateLimit() throws Exception {
        var messages = mock(ChatMessageRepository.class);
        var matches = mock(MatchRepository.class);
        var socket = mock(MatchWebSocketHandler.class);
        var ai = mock(AiService.class);
        var chat = new ChatService(messages, matches, socket, ai);

        var match = new Match();
        match.setId("demo");
        var user = new User();
        user.setId(UUID.randomUUID());
        user.setName("ConcurrentFan");

        when(matches.findById("demo")).thenReturn(Optional.of(match));
        when(ai.moderate(anyString())).thenReturn(new ModerationResult(true, "GEMINI"));
        when(messages.save(any(ChatMessage.class))).thenAnswer(inv -> {
            ChatMessage m = inv.getArgument(0);
            m.setId(UUID.randomUUID());
            return m;
        });

        int threads = 12;
        var startGate = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(threads);
        var succeeded = new AtomicInteger();
        var rateLimited = new AtomicInteger();
        var futures = new ArrayList<java.util.concurrent.Future<?>>();

        for (int i = 0; i < threads; i++) {
            int idx = i;
            futures.add(pool.submit(() -> {
                try {
                    startGate.await();
                    chat.post("demo", "Msg " + idx, user);
                    succeeded.incrementAndGet();
                } catch (ApiException e) {
                    if (e.getStatus() == 429) rateLimited.incrementAndGet();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));
        }
        startGate.countDown();
        for (var f : futures) f.get(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertEquals(5, succeeded.get());
        assertEquals(7, rateLimited.get());
        verify(ai, times(5)).moderate(anyString());
        verify(messages, times(5)).save(any(ChatMessage.class));
    }

    @Test
    void blockedChatMessageReturns422AndSkipsAiAndPersistence() {
        var messages = mock(ChatMessageRepository.class);
        var matches = mock(MatchRepository.class);
        var socket = mock(MatchWebSocketHandler.class);
        var ai = mock(AiService.class);
        var chat = new ChatService(messages, matches, socket, ai);

        var match = new Match();
        match.setId("demo");
        var user = new User();
        user.setId(UUID.randomUUID());
        user.setName("Fan");

        when(matches.findById("demo")).thenReturn(Optional.of(match));

        var ex = assertThrows(ApiException.class, () -> chat.post("demo", "You are an idiot", user));
        assertEquals(422, ex.getStatus());
        verify(ai, never()).moderate(anyString());
        verify(messages, never()).save(any(ChatMessage.class));
    }

    @Test
    void aiModerationTimeoutFallsBackSafelyWithoutCorruptingChat() throws Exception {
        var ai = new AiService("test-key", "gemini-2.0-flash",
                mock(BallRepository.class), mock(InningRepository.class),
                mock(MatchRepository.class), mock(MatchWebSocketHandler.class));
        Field f = AiService.class.getDeclaredField("geminiClient");
        f.setAccessible(true);
        f.set(ai, WebClient.builder()
                .exchangeFunction(req -> Mono.error(new RuntimeException("Read timeout")))
                .build());

        ModerationResult result = ai.moderate("Nice bowling!");
        assertTrue(result.safe());
        assertEquals("LOCAL_FALLBACK", result.source());
    }

    @Test
    void chatPostIsNotAnnotatedTransactionalSoAiDoesNotHoldDbConnection() throws Exception {
        Method post = ChatService.class.getMethod("post", String.class, String.class, User.class);
        assertFalse(post.isAnnotationPresent(Transactional.class),
                "ChatService.post must not hold a DB transaction open during external AI moderation");
    }

    @Test
    void chatHistoryUsesBoundedJoinFetchQuery() {
        var messages = mock(ChatMessageRepository.class);
        var matches = mock(MatchRepository.class);
        var socket = mock(MatchWebSocketHandler.class);
        var ai = mock(AiService.class);
        var chat = new ChatService(messages, matches, socket, ai);

        when(matches.findById("demo")).thenReturn(Optional.of(new Match()));
        when(messages.findRecentWithUsersByMatchId(eq("demo"), eq(PageRequest.of(0, 100))))
                .thenReturn(List.of());

        assertEquals(0, chat.history("demo").size());
        verify(messages).findRecentWithUsersByMatchId("demo", PageRequest.of(0, 100));
        verify(messages, never()).findTop100ByMatchIdOrderByCreatedAtDesc(anyString());
    }
}
