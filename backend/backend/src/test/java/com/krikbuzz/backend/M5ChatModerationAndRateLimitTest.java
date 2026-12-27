package com.krikbuzz.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.backend.entity.ChatMessage;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.entity.User;
import com.krikbuzz.backend.repository.ChatMessageRepository;
import com.krikbuzz.backend.repository.MatchRepository;
import com.krikbuzz.backend.repository.UserRepository;
import com.krikbuzz.backend.service.ChatModerationService;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:krikbuzz_m5;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"
})
class M5ChatModerationAndRateLimitTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ChatMessageRepository chatMessageRepository;

    @Autowired
    private MatchRepository matchRepository;

    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private ChatModerationService chatModerationService;

    @Test
    void chatEnforcesAuthModeration422RateLimit429AndLatest100History() throws Exception {
        String email = "chatter-" + UUID.randomUUID() + "@test.com";
        MvcResult signupRes = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"Password123","name":"ChatFan"}
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andReturn();

        String token = objectMapper.readTree(signupRes.getResponse().getContentAsString())
                .get("token").asText();

        // Abusive message returns 422 and is not persisted.
        doThrow(new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "Your message was rejected by chat moderation."))
                .when(chatModerationService).checkMessage("abusive message");

        mockMvc.perform(post("/api/matches/demo/chat")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"abusive message\"}"))
                .andExpect(status().is(422));

        mockMvc.perform(get("/api/matches/demo/chat"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        // Allow clean messages and verify concurrent rate limit (max 5 in 10s).
        doNothing().when(chatModerationService).checkMessage(anyString());

        String burstEmail = "burst-" + UUID.randomUUID() + "@test.com";
        MvcResult burstSignup = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"Password123","name":"BurstFan"}
                                """.formatted(burstEmail)))
                .andExpect(status().isCreated())
                .andReturn();
        String burstToken = objectMapper.readTree(burstSignup.getResponse().getContentAsString())
                .get("token").asText();

        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Callable<Integer>> calls = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            final int idx = i;
            calls.add(() -> mockMvc.perform(post("/api/matches/demo/chat")
                            .header("Authorization", "Bearer " + burstToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"text\":\"Go India " + idx + "!\"}"))
                    .andReturn()
                    .getResponse()
                    .getStatus());
        }
        List<Future<Integer>> futures = pool.invokeAll(calls);
        pool.shutdown();

        int createdCount = 0;
        int rateLimitedCount = 0;
        for (Future<Integer> f : futures) {
            int status = f.get();
            if (status == 201) createdCount++;
            if (status == 429) rateLimitedCount++;
        }

        assertThat(createdCount).isEqualTo(5);
        assertThat(rateLimitedCount).isEqualTo(3);

        // Real ChatModerationService unit checks: abuse throws 422 offline/fallback, benign chat succeeds.
        ChatModerationService realService = new ChatModerationService(objectMapper);
        realService.checkMessage("hi");
        realService.checkMessage("What a six by Kohli!");
        assertThatThrownBy(() -> realService.checkMessage("kill yourself loser"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(422));
        assertThatThrownBy(() -> realService.checkMessage("you are an idiot"))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode().value())
                        .isEqualTo(422));

        // Verify > 100 chat messages returns newest 100 in chronological order.
        Match demo = matchRepository.findBySlug("demo").orElseThrow();
        User chatFan = userRepository.findByEmail(email).orElseThrow();
        for (int i = 1; i <= 115; i++) {
            ChatMessage cm = new ChatMessage();
            cm.setMatch(demo);
            cm.setUser(chatFan);
            cm.setMessage("HistoryMsg-" + i);
            chatMessageRepository.save(cm);
        }

        MvcResult historyRes = mockMvc.perform(get("/api/matches/demo/chat"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode arr = objectMapper.readTree(historyRes.getResponse().getContentAsString());
        assertThat(arr.size()).isEqualTo(100);
        assertThat(arr.get(99).path("message").asText()).isEqualTo("HistoryMsg-115");
        assertThat(arr.get(0).path("message").asText()).isEqualTo("HistoryMsg-16");
    }
}
