package com.krikbuzz.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import com.krikbuzz.backend.dto.MatchScore;
import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.repository.BallRepository;
import com.krikbuzz.backend.repository.MatchRepository;
import com.krikbuzz.backend.service.BallService;
import com.krikbuzz.backend.service.DemoMatchSimulator;

@SpringBootTest
@AutoConfigureMockMvc
class M2SimulatorAndScoringTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MatchRepository matchRepository;

    @Autowired
    private BallRepository ballRepository;

    @Autowired
    private BallService ballService;

    @Autowired
    private DemoMatchSimulator demoMatchSimulator;

    @Test
    void demoSlugEndpointsAnd404Work() throws Exception {
        demoMatchSimulator.simulateDelivery();

        mockMvc.perform(get("/api/matches/demo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slug").value("demo"));

        mockMvc.perform(get("/api/matches/demo/score"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.inningsNumber").isNumber());

        mockMvc.perform(get("/api/matches/demo/balls").param("since", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balls").isArray())
                .andExpect(jsonPath("$.balls[0].seq").isNumber());

        mockMvc.perform(get("/api/matches/does-not-exist/score"))
                .andExpect(status().isNotFound());
    }

    @Test
    void scoreCalculationHandlesExtrasOversAndTargetAccurately() {
        Match match = new Match();
        match.setTeamA("India");
        match.setTeamB("Australia");
        match.setStatus("LIVE");

        List<Ball> balls = new ArrayList<>();
        // First innings: 1 wide + 6 legal balls totaling 15 runs (10+5 extras? no: 1 wide + 4+6+1+2+1+0 = 15)
        balls.add(makeBall(1, 0, 1, 0, 1, "WIDE", false, false, 1L));
        balls.add(makeBall(1, 0, 1, 4, 0, null, true, false, 2L));
        balls.add(makeBall(1, 0, 2, 6, 0, null, true, false, 3L));
        balls.add(makeBall(1, 0, 3, 1, 0, null, true, false, 4L));
        balls.add(makeBall(1, 0, 4, 2, 0, null, true, false, 5L));
        balls.add(makeBall(1, 0, 5, 1, 0, null, true, false, 6L));
        balls.add(makeBall(1, 0, 6, 0, 0, null, true, true, 7L));

        MatchScore firstInnScore = ballService.getMatchScore(match, balls);
        assertThat(firstInnScore.getInningsNumber()).isEqualTo(1);
        assertThat(firstInnScore.getTotalRuns()).isEqualTo(15);
        assertThat(firstInnScore.getWickets()).isEqualTo(1);
        assertThat(firstInnScore.getLegalBalls()).isEqualTo(6);
        assertThat(firstInnScore.getOvers()).isEqualTo("1.0");
        assertThat(firstInnScore.getRunRate()).isEqualTo(15.0);

        // Second innings: 1 no-ball (1 run) + 3 legal balls (4 runs) -> 5/0 in 0.3 overs, target 16
        balls.add(makeBall(2, 0, 1, 0, 1, "NO_BALL", false, false, 8L));
        balls.add(makeBall(2, 0, 1, 4, 0, null, true, false, 9L));
        balls.add(makeBall(2, 0, 2, 0, 0, null, true, false, 10L));
        balls.add(makeBall(2, 0, 3, 0, 0, null, true, false, 11L));

        MatchScore chaseScore = ballService.getMatchScore(match, balls);
        assertThat(chaseScore.getInningsNumber()).isEqualTo(2);
        assertThat(chaseScore.getFirstInningsRuns()).isEqualTo(15);
        assertThat(chaseScore.getFirstInningsOvers()).isEqualTo("1.0");
        assertThat(chaseScore.getTarget()).isEqualTo(16);
        assertThat(chaseScore.getTotalRuns()).isEqualTo(5);
        assertThat(chaseScore.getLegalBalls()).isEqualTo(3);
        assertThat(chaseScore.getOvers()).isEqualTo("0.3");
        assertThat(chaseScore.getRunsRequired()).isEqualTo(11);
        assertThat(chaseScore.getBallsRemaining()).isEqualTo(117);
        assertThat(chaseScore.getRunRate()).isEqualTo(10.0);
    }

    @Test
    void concurrentAndCompletedLoopSimulationMaintainsStrictlyIncreasingSequences() throws Exception {
        Match demo = matchRepository.findBySlug("demo").orElseThrow();

        // Mark completed to verify simulator seamlessly rolls to next cycle without skipping or resetting seq.
        long seqBefore = ballRepository.findMaxEventSequence(demo.getId());
        demo.setStatus("COMPLETED");
        matchRepository.save(demo);

        boolean produced = demoMatchSimulator.simulateDelivery(demo.getId());
        assertThat(produced).isTrue();
        long seqAfterRollover = ballRepository.findMaxEventSequence(demo.getId());
        assertThat(seqAfterRollover).isEqualTo(seqBefore + 1);

        // Concurrent simulation calls must never generate duplicate sequence numbers.
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            tasks.add(() -> demoMatchSimulator.simulateDelivery(demo.getId()));
        }

        List<Future<Boolean>> results = pool.invokeAll(tasks);
        pool.shutdown();
        for (Future<Boolean> future : results) {
            assertThat(future.get()).isTrue();
        }

        List<Ball> allBalls = ballRepository.findByMatch_IdOrderByEventSequenceAsc(demo.getId());
        Set<Long> uniqueSeqs = new HashSet<>();
        long prev = 0L;
        for (Ball ball : allBalls) {
            assertThat(ball.getEventSequence()).isGreaterThan(prev);
            assertThat(uniqueSeqs.add(ball.getEventSequence())).isTrue();
            prev = ball.getEventSequence();
        }
    }

    @Test
    void inningsEndGeneratesThreeHighlightInningsSummary() throws Exception {
        Match summaryMatch = new Match();
        summaryMatch.setSlug("summary-test-" + java.util.UUID.randomUUID());
        summaryMatch.setTeamA("India");
        summaryMatch.setTeamB("Australia");
        summaryMatch.setStatus("LIVE");
        summaryMatch.setMatchType("T20");
        summaryMatch = matchRepository.save(summaryMatch);

        // Record 10 wickets in innings 1 to trigger innings completion summary.
        for (int i = 1; i <= 10; i++) {
            Ball b = makeBall(1, 0, Math.min(i, 6), i == 1 ? 6 : 0, 0, null, true, true, (long) i);
            b.setMatch(summaryMatch);
            b.setMatchCycle(1);
            b.setBatter("Batter " + i);
            b.setBowler("Mitchell Starc");
            ballRepository.save(b);
        }

        List<Ball> inn1 = ballRepository.findCycleBalls(summaryMatch.getId(), 1);
        com.krikbuzz.backend.service.GeminiCommentaryService commentaryService =
                new com.krikbuzz.backend.service.GeminiCommentaryService(
                        ballRepository, matchRepository, null, new com.fasterxml.jackson.databind.ObjectMapper(), "", false);
        String summary = commentaryService.buildDeterministicInningsSummary(summaryMatch, 1, inn1);
        assertThat(summary).contains("Innings 1 Highlights");
        assertThat(summary).contains("Total: 6/10");
        assertThat(summary).contains("Top scorer: Batter 1");
        assertThat(summary).contains("Leading bowler: Mitchell Starc");
    }

    private Ball makeBall(
            int innings,
            int over,
            int ballNo,
            int runs,
            int extras,
            String extraType,
            boolean legal,
            boolean wicket,
            long seq) {
        Ball b = new Ball();
        b.setInningsNumber(innings);
        b.setOverNumber(over);
        b.setBallNumber(ballNo);
        b.setRuns(runs);
        b.setExtras(extras);
        b.setExtraType(extraType);
        b.setLegalDelivery(legal);
        b.setWicket(wicket);
        b.setEventSequence(seq);
        return b;
    }
}
