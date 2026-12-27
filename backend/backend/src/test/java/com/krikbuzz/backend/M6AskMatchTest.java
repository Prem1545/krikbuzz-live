package com.krikbuzz.backend;

import static org.hamcrest.Matchers.containsString;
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

import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.repository.BallRepository;
import com.krikbuzz.backend.repository.MatchRepository;

@SpringBootTest
@AutoConfigureMockMvc
class M6AskMatchTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MatchRepository matchRepository;

    @Autowired
    private BallRepository ballRepository;

    @Test
    void askMatchAnswersTopScorerFromDbAndRefusesUnanswerableQuestions() throws Exception {
        Match match = new Match();
        match.setSlug("ask-test-" + UUID.randomUUID());
        match.setTeamA("India");
        match.setTeamB("Australia");
        match.setVenue("Hyderabad");
        match.setStatus("LIVE");
        match.setMatchType("T20");
        match = matchRepository.save(match);

        Ball b1 = new Ball();
        b1.setMatch(match);
        b1.setMatchCycle(1);
        b1.setInningsNumber(1);
        b1.setOverNumber(0);
        b1.setBallNumber(1);
        b1.setBatter("Rohit Sharma");
        b1.setBowler("Mitchell Starc");
        b1.setRuns(4);
        b1.setExtras(0);
        b1.setLegalDelivery(true);
        b1.setWicket(false);
        b1.setEventSequence(1L);
        b1.setCommentary("FOUR! Crisp drive!");
        ballRepository.save(b1);

        Ball b2 = new Ball();
        b2.setMatch(match);
        b2.setMatchCycle(1);
        b2.setInningsNumber(1);
        b2.setOverNumber(0);
        b2.setBallNumber(2);
        b2.setBatter("Virat Kohli");
        b2.setBowler("Mitchell Starc");
        b2.setRuns(6);
        b2.setExtras(0);
        b2.setLegalDelivery(true);
        b2.setWicket(false);
        b2.setEventSequence(2L);
        b2.setCommentary("SIX! Massive hit!");
        ballRepository.save(b2);

        // Score query returns exact score from DB.
        mockMvc.perform(post("/api/matches/" + match.getSlug() + "/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"What is the current score?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer", containsString("10/0")))
                .andExpect(jsonPath("$.answer", containsString("0.2 overs")));

        // Top scorer query returns exact leading batter from stored deliveries.
        mockMvc.perform(post("/api/matches/" + match.getSlug() + "/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"Who is the top scorer?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer", containsString("Virat Kohli")))
                .andExpect(jsonPath("$.answer", containsString("6 runs")));

        // Sixes query returns exact count from DB.
        mockMvc.perform(post("/api/matches/" + match.getSlug() + "/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"How many sixes have been hit?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer", containsString("1")));

        // Unanswerable question must be refused cleanly.
        mockMvc.perform(post("/api/matches/" + match.getSlug() + "/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"Who won the toss and what is the weather?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer", containsString("cannot answer")));

        // Empty question returns 400.
        mockMvc.perform(post("/api/matches/" + match.getSlug() + "/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"   \"}"))
                .andExpect(status().isBadRequest());

        // Missing match returns 404.
        mockMvc.perform(post("/api/matches/missing-ask/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"What is the score?\"}"))
                .andExpect(status().isNotFound());
    }
}
