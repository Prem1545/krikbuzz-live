package com.krikbuzz.backend.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.locks.ReentrantLock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.krikbuzz.backend.dto.MatchScore;
import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.repository.BallRepository;
import com.krikbuzz.backend.repository.MatchRepository;

@Component
public class DemoMatchSimulator {

    private static final Logger logger =
            LoggerFactory.getLogger(DemoMatchSimulator.class);

    private static final List<String> TEAM_A_BATTERS = List.of(
            "Rohit Sharma", "Shubman Gill", "Virat Kohli", "Suryakumar Yadav",
            "Rishabh Pant", "Hardik Pandya", "Ravindra Jadeja", "Axar Patel",
            "Kuldeep Yadav", "Arshdeep Singh", "Jasprit Bumrah"
    );

    private static final List<String> TEAM_A_BOWLERS = List.of(
            "Jasprit Bumrah", "Arshdeep Singh", "Hardik Pandya",
            "Kuldeep Yadav", "Ravindra Jadeja"
    );

    private static final List<String> TEAM_B_BATTERS = List.of(
            "Travis Head", "Mitchell Marsh", "Steve Smith", "Josh Inglis",
            "Glenn Maxwell", "Marcus Stoinis", "Tim David", "Pat Cummins",
            "Mitchell Starc", "Adam Zampa", "Josh Hazlewood"
    );

    private static final List<String> TEAM_B_BOWLERS = List.of(
            "Mitchell Starc", "Josh Hazlewood", "Pat Cummins",
            "Adam Zampa", "Glenn Maxwell"
    );

    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final BallService ballService;
    private final LiveMatchBroadcaster broadcaster;
    private final PredictionService predictionService;
    private final OverPredictionService overPredictionService;
    private final GeminiCommentaryService geminiCommentaryService;
    private final MatchLockRegistry matchLockRegistry;
    private final TransactionTemplate transactionTemplate;

    private final Random random = new Random();

    public DemoMatchSimulator(
            MatchRepository matchRepository,
            BallRepository ballRepository,
            BallService ballService,
            LiveMatchBroadcaster broadcaster,
            PredictionService predictionService,
            OverPredictionService overPredictionService,
            GeminiCommentaryService geminiCommentaryService,
            MatchLockRegistry matchLockRegistry,
            PlatformTransactionManager transactionManager) {

        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.ballService = ballService;
        this.broadcaster = broadcaster;
        this.predictionService = predictionService;
        this.overPredictionService = overPredictionService;
        this.geminiCommentaryService = geminiCommentaryService;
        this.matchLockRegistry = matchLockRegistry;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    // Automatic simulation: at least one delivery every 3 seconds.
    @Scheduled(fixedRate = 2800)
    public void simulateDelivery() {
        Match match = matchRepository.findBySlug("demo").orElse(null);
        if (match == null) {
            return;
        }
        simulateDelivery(match.getId());
    }

    // Manual simulation: triggered by the ADMIN endpoint or scheduler.
    public boolean simulateDelivery(Long matchId) {
        ReentrantLock lock = matchLockRegistry.lockFor(matchId);
        lock.lock();
        try {
            Boolean result = transactionTemplate.execute(
                    status -> simulateDeliveryInTransaction(matchId));
            return Boolean.TRUE.equals(result);
        } finally {
            lock.unlock();
        }
    }

    private boolean simulateDeliveryInTransaction(Long matchId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Match not found"));

        if (!"demo".equalsIgnoreCase(match.getSlug())) {
            throw new IllegalArgumentException(
                    "Manual simulation is available only for the demo match");
        }

        // Loop seamlessly to a fresh match cycle without stopping deliveries
        // and without deleting historical deliveries or resetting sequence numbers.
        if ("COMPLETED".equalsIgnoreCase(match.getStatus())) {
            predictionService.clearMatchPredictions(match.getId());
            overPredictionService.clearMatchPredictions(match.getId());

            match.setCurrentCycle(match.effectiveCycle() + 1);
            match.setStatus("LIVE");
            match.setScoringCompleted(false);
            match.setCompletedAt(null);
            match.setInningsSummary(null);
            matchRepository.save(match);
        }

        int cycle = match.effectiveCycle();
        List<Ball> previousBalls =
                ballRepository.findCycleBalls(match.getId(), cycle);

        int innings = previousBalls.isEmpty()
                ? 1
                : previousBalls.get(previousBalls.size() - 1)
                        .getInningsNumber();

        int legalBalls = 0;
        int wickets = 0;
        int firstInningsRuns = 0;
        int currentInningsRuns = 0;

        for (Ball previousBall : previousBalls) {
            int deliveryRuns = value(previousBall.getRuns())
                    + value(previousBall.getExtras());

            if (previousBall.getInningsNumber() == 1) {
                firstInningsRuns += deliveryRuns;
            }

            if (previousBall.getInningsNumber() == innings) {
                currentInningsRuns += deliveryRuns;
                if (previousBall.isLegalDelivery()) {
                    legalBalls++;
                }
                if (previousBall.isWicket()) {
                    wickets++;
                }
            }
        }

        if (innings == 1 && (legalBalls >= 120 || wickets >= 10)) {
            innings = 2;
            legalBalls = 0;
            wickets = 0;
            currentInningsRuns = 0;
        }

        if (innings == 2
                && (legalBalls >= 120
                || wickets >= 10
                || currentInningsRuns > firstInningsRuns)) {
            completeMatch(match);
            predictionService.scoreCompletedMatch(match);

            // Start fresh cycle immediately so no delivery tick is skipped.
            predictionService.clearMatchPredictions(match.getId());
            overPredictionService.clearMatchPredictions(match.getId());
            match.setCurrentCycle(match.effectiveCycle() + 1);
            match.setStatus("LIVE");
            match.setScoringCompleted(false);
            match.setCompletedAt(null);
            match.setInningsSummary(null);
            matchRepository.save(match);

            cycle = match.effectiveCycle();
            previousBalls = List.of();
            innings = 1;
            legalBalls = 0;
            wickets = 0;
            firstInningsRuns = 0;
            currentInningsRuns = 0;
        }

        long dbMaxSeq = ballRepository.findMaxEventSequence(match.getId());
        long trackedLastSeq = match.getLastEventSequence() == null
                ? 0L
                : match.getLastEventSequence();
        long nextSeq = Math.max(dbMaxSeq, trackedLastSeq) + 1L;

        String[] activePair = resolveCurrentBatterAndBowler(
                previousBalls, innings, legalBalls / 6);

        Ball ball = createDelivery(
                match,
                cycle,
                innings,
                legalBalls,
                nextSeq,
                activePair[0],
                activePair[1]
        );

        ballRepository.saveAndFlush(ball);

        match.setLastEventSequence(nextSeq);

        int updatedLegalBalls = legalBalls + (ball.isLegalDelivery() ? 1 : 0);
        int updatedRuns = currentInningsRuns
                + value(ball.getRuns())
                + value(ball.getExtras());
        int updatedWickets = wickets + (ball.isWicket() ? 1 : 0);

        List<Ball> updatedCycleBalls = new ArrayList<>(previousBalls.size() + 1);
        updatedCycleBalls.addAll(previousBalls);
        updatedCycleBalls.add(ball);

        boolean firstInningsJustEnded =
                innings == 1 && (updatedLegalBalls >= 120 || updatedWickets >= 10);
        boolean secondInningsJustEnded =
                innings == 2
                && (updatedRuns > firstInningsRuns
                || updatedLegalBalls >= 120
                || updatedWickets >= 10);

        if (firstInningsJustEnded) {
            List<Ball> inn1Balls = updatedCycleBalls.stream()
                    .filter(b -> Integer.valueOf(1).equals(b.getInningsNumber()))
                    .toList();
            match.setInningsSummary(
                    geminiCommentaryService.buildDeterministicInningsSummary(
                            match, 1, inn1Balls));
        }

        if (secondInningsJustEnded) {
            List<Ball> inn2Balls = updatedCycleBalls.stream()
                    .filter(b -> Integer.valueOf(2).equals(b.getInningsNumber()))
                    .toList();
            match.setInningsSummary(
                    geminiCommentaryService.buildDeterministicInningsSummary(
                            match, 2, inn2Balls));
            completeMatch(match);
            predictionService.scoreCompletedMatch(match);
        } else {
            matchRepository.save(match);
        }

        MatchScore score = ballService.getMatchScore(match, updatedCycleBalls);

        // Score over predictions using already-loaded cycle balls.
        overPredictionService.scoreCompletedOver(match, ball, updatedCycleBalls);

        // Broadcast the delivery immediately (native /ws afterCommit + STOMP).
        broadcaster.broadcastBall(match, ball, score);

        // Generate AI commentary & optional AI innings summary asynchronously after commit.
        Long ballId = ball.getId();
        Long mId = match.getId();
        int finalInnings = innings;
        int finalCycle = cycle;
        boolean summarize = firstInningsJustEnded || secondInningsJustEnded;

        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        try {
                            geminiCommentaryService.generateCommentary(ballId);
                            if (summarize) {
                                geminiCommentaryService.generateInningsSummary(
                                        mId, finalInnings, finalCycle);
                            }
                        } catch (Exception ex) {
                            logger.warn(
                                    "Could not schedule AI task for ball {}: {}",
                                    ballId, ex.getMessage());
                        }
                    }
                }
        );

        return true;
    }

    private String[] resolveCurrentBatterAndBowler(
            List<Ball> previousBalls,
            int innings,
            int overNumber) {

        List<String> batters = innings == 1 ? TEAM_A_BATTERS : TEAM_B_BATTERS;
        List<String> bowlers = innings == 1 ? TEAM_B_BOWLERS : TEAM_A_BOWLERS;

        int strikerIdx = 0;
        int nonStrikerIdx = 1;
        int nextBatterIdx = 2;
        int legalCount = 0;

        for (Ball prev : previousBalls) {
            if (!Integer.valueOf(innings).equals(prev.getInningsNumber())) {
                continue;
            }
            if (prev.isWicket()) {
                strikerIdx = Math.min(nextBatterIdx, batters.size() - 1);
                if (nextBatterIdx < batters.size() - 1) {
                    nextBatterIdx++;
                }
            } else if (value(prev.getRuns()) % 2 == 1) {
                int tmp = strikerIdx;
                strikerIdx = nonStrikerIdx;
                nonStrikerIdx = tmp;
            }
            if (prev.isLegalDelivery()) {
                legalCount++;
                if (legalCount % 6 == 0) {
                    int tmp = strikerIdx;
                    strikerIdx = nonStrikerIdx;
                    nonStrikerIdx = tmp;
                }
            }
        }

        String batter = batters.get(strikerIdx);
        String bowler = bowlers.get(overNumber % bowlers.size());
        return new String[] { batter, bowler };
    }

    private void completeMatch(Match match) {
        match.setStatus("COMPLETED");
        match.setCompletedAt(LocalDateTime.now());
        matchRepository.save(match);
    }

    private Ball createDelivery(
            Match match,
            int cycle,
            int innings,
            int legalBalls,
            long eventSequence,
            String batter,
            String bowler) {

        Ball ball = new Ball();

        ball.setMatch(match);
        ball.setMatchCycle(cycle);
        ball.setInningsNumber(innings);
        ball.setEventSequence(eventSequence);

        ball.setOverNumber(legalBalls / 6);
        ball.setBallNumber((legalBalls % 6) + 1);

        ball.setBatter(batter);
        ball.setBowler(bowler);

        int chance = random.nextInt(100);

        int runs;
        int extras = 0;
        String extraType = null;
        boolean legalDelivery = true;
        boolean wicket = false;
        String wicketType = null;

        if (chance < 5) {
            runs = 0;
            extras = 1;
            extraType = "WIDE";
            legalDelivery = false;

        } else if (chance < 8) {
            runs = 0;
            extras = 1;
            extraType = "NO_BALL";
            legalDelivery = false;

        } else if (chance < 16) {
            runs = 0;
            wicket = true;
            wicketType = "BOWLED";

        } else if (chance < 48) {
            runs = 0;

        } else if (chance < 73) {
            runs = 1;

        } else if (chance < 83) {
            runs = 2;

        } else if (chance < 94) {
            runs = 4;

        } else {
            runs = 6;
        }

        ball.setRuns(runs);
        ball.setExtras(extras);
        ball.setExtraType(extraType);
        ball.setLegalDelivery(legalDelivery);
        ball.setWicket(wicket);
        ball.setWicketType(wicketType);

        ball.setCommentary(
                createCommentary(batter, bowler, runs, wicket, extraType));

        return ball;
    }

    private String createCommentary(
            String batter,
            String bowler,
            int runs,
            boolean wicket,
            String extraType) {

        if (wicket) {
            return "OUT! " + bowler + " dismisses " + batter + "!";
        }

        if ("WIDE".equals(extraType)) {
            return "Wide from " + bowler + "! One extra run.";
        }

        if ("NO_BALL".equals(extraType)) {
            return "No ball by " + bowler + "! One extra run.";
        }

        if (runs == 0) {
            return "Dot ball by " + bowler + " to " + batter + ".";
        }

        if (runs == 4) {
            return "FOUR! " + batter + " creams " + bowler + " to the boundary!";
        }

        if (runs == 6) {
            return "SIX! " + batter + " launches " + bowler + " over the ropes!";
        }

        return batter + " takes " + runs + (runs == 1 ? " run." : " runs.");
    }

    private int value(Integer number) {
        return number == null ? 0 : number;
    }
}
