package com.krikbuzz.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.repository.BallRepository;
import com.krikbuzz.backend.repository.MatchRepository;
import com.krikbuzz.backend.service.OverPredictionService;

@SpringBootTest
@AutoConfigureMockMvc
class M4PredictionsAndLeaderboardTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MatchRepository matchRepository;

    @Autowired
    private BallRepository ballRepository;

    @Autowired
    private OverPredictionService overPredictionService;

    @Test
    void overPredictionValidationDuplicatesLockingAndScoring() throws Exception {
        // Use a dedicated test match so live demo cycle state never interferes.
        Match match = new Match();
        match.setSlug("pred-test-" + UUID.randomUUID());
        match.setTeamA("India");
        match.setTeamB("England");
        match.setStatus("LIVE");
        match.setMatchType("T20");
        match = matchRepository.save(match);

        String token1 = signupFan("pred1-" + UUID.randomUUID() + "@test.com", "PredOne");
        String token2 = signupFan("pred2-" + UUID.randomUUID() + "@test.com", "PredTwo");
        String token3 = signupFan("pred3-" + UUID.randomUUID() + "@test.com", "PredThree");

        // Before ball 1, Innings 1 Over 0 is open. Over 1 is rejected.
        mockMvc.perform(post("/api/matches/" + match.getSlug() + "/predictions")
                        .header("Authorization", "Bearer " + token1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":1,\"bucket\":\"0-5\"}"))
                .andExpect(status().isBadRequest());

        // Invalid over 20 rejected.
        mockMvc.perform(post("/api/matches/" + match.getSlug() + "/predictions")
                        .header("Authorization", "Bearer " + token1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":20,\"bucket\":\"0-5\"}"))
                .andExpect(status().isBadRequest());

        // Fan 1 predicts 6-10, Fan 2 predicts 0-5, Fan 3 predicts 11+ for (1, 0).
        mockMvc.perform(post("/api/matches/" + match.getSlug() + "/predictions")
                        .header("Authorization", "Bearer " + token1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":0,\"bucket\":\"6-10\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.bucket").value("6-10"));

        mockMvc.perform(post("/api/matches/" + match.getSlug() + "/predictions")
                        .header("Authorization", "Bearer " + token2)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":0,\"bucket\":\"0-5\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/matches/" + match.getSlug() + "/predictions")
                        .header("Authorization", "Bearer " + token3)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":0,\"bucket\":\"11+\"}"))
                .andExpect(status().isCreated());

        // Duplicate prediction for same fan & over returns 409 Conflict.
        mockMvc.perform(post("/api/matches/" + match.getSlug() + "/predictions")
                        .header("Authorization", "Bearer " + token1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"innings\":1,\"over\":0,\"bucket\":\"0-5\"}"))
                .andExpect(status().isConflict());

        // Bowl 6 legal deliveries in Innings 1 Over 0 totaling 12 runs (bucket "11+").
        for (int i = 1; i <= 6; i++) {
            Ball ball = new Ball();
            ball.setMatch(match);
            ball.setMatchCycle(1);
            ball.setInningsNumber(1);
            ball.setOverNumber(0);
            ball.setBallNumber(i);
            ball.setRuns(2);
            ball.setExtras(0);
            ball.setLegalDelivery(true);
            ball.setWicket(false);
            ball.setEventSequence((long) i);
            ball = ballRepository.save(ball);

            // Once first ball of over 0 starts, predicting over 0 must lock!
            if (i == 1) {
                String lateToken = signupFan("late-" + UUID.randomUUID() + "@test.com", "LateFan");
                mockMvc.perform(post("/api/matches/" + match.getSlug() + "/predictions")
                                .header("Authorization", "Bearer " + lateToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"innings\":1,\"over\":0,\"bucket\":\"6-10\"}"))
                        .andExpect(status().isBadRequest());
            }

            if (i == 6) {
                overPredictionService.scoreCompletedOver(match, ball);
            }
        }

        // Verify scoring: Fan 3 (11+) = 10 pts, Fan 1 (6-10, adjacent) = 3 pts, Fan 2 (0-5) = 0 pts.
        mockMvc.perform(get("/api/matches/" + match.getSlug() + "/leaderboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].username").value("PredThree"))
                .andExpect(jsonPath("$[0].totalPoints").value(10))
                .andExpect(jsonPath("$[1].username").value("PredOne"))
                .andExpect(jsonPath("$[1].totalPoints").value(3))
                .andExpect(jsonPath("$[2].username").value("PredTwo"))
                .andExpect(jsonPath("$[2].totalPoints").value(0));

        // Verify leaderboard remains intact even after clearing current-cycle OverPredictions.
        overPredictionService.clearMatchPredictions(match.getId());
        mockMvc.perform(get("/api/matches/" + match.getSlug() + "/leaderboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].totalPoints").value(10));

        // Verify nonexistent match returns 404.
        mockMvc.perform(get("/api/matches/missing-match-xyz/leaderboard"))
                .andExpect(status().isNotFound());
    }

    private String signupFan(String email, String name) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"Password123","name":"%s"}
                                """.formatted(email, name)))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString())
                .get("token").asText();
    }
}
