
package com.krikbuzz.backend.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Random;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.repository.BallRepository;
import com.krikbuzz.backend.repository.MatchRepository;

@Component
public class DemoMatchSimulator {

    private static final int RESULT_DISPLAY_SECONDS = 30;

    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final LiveMatchBroadcaster broadcaster;
    private final PredictionService predictionService;
    private final OverPredictionService overPredictionService;
    private final GeminiCommentaryService geminiCommentaryService;

    private final Random random = new Random();

    public DemoMatchSimulator(
            MatchRepository matchRepository,
            BallRepository ballRepository,
            LiveMatchBroadcaster broadcaster,
            PredictionService predictionService,
            OverPredictionService overPredictionService,
            GeminiCommentaryService geminiCommentaryService) {

        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.broadcaster = broadcaster;
        this.predictionService = predictionService;
        this.overPredictionService = overPredictionService;
        this.geminiCommentaryService = geminiCommentaryService;
    }

    // Automatic simulation: one delivery every three seconds.
    @Scheduled(fixedRate = 3000)
    @Transactional
    public synchronized void simulateDelivery() {

        Match match = matchRepository.findBySlug("demo")
                .orElse(null);

        if (match == null) {
            return;
        }

        simulateDeliveryForMatch(match);
    }

    // Manual simulation: triggered by the ADMIN endpoint.
    @Transactional
    public synchronized boolean simulateDelivery(Long matchId) {

        Match match = matchRepository.findById(matchId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Match not found"));

        if (!"demo".equalsIgnoreCase(match.getSlug())) {
            throw new IllegalArgumentException(
                    "Manual simulation is available only for the demo match");
        }

        return simulateDeliveryForMatch(match);
    }

    private boolean simulateDeliveryForMatch(Match match) {

        List<Ball> previousBalls =
                ballRepository.findByMatch_IdOrderByEventSequenceAsc(
                        match.getId());

        // Keep the completed match visible for 30 seconds.
        if ("COMPLETED".equalsIgnoreCase(match.getStatus())) {

            if (match.getCompletedAt() == null) {
                match.setCompletedAt(LocalDateTime.now());
                matchRepository.save(match);
                return false;
            }

            LocalDateTime resetTime =
                    match.getCompletedAt()
                            .plusSeconds(RESULT_DISPLAY_SECONDS);

            if (LocalDateTime.now().isBefore(resetTime)) {
                return false;
            }

            // Start a fresh demo after the result display period.
            predictionService.clearMatchPredictions(match.getId());
            overPredictionService.clearMatchPredictions(match.getId());

            ballRepository.deleteAll(previousBalls);

            match.setStatus("LIVE");
            match.setScoringCompleted(false);
            match.setCompletedAt(null);

            matchRepository.save(match);

            previousBalls = List.of();
        }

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

        if (innings == 1 &&
                (legalBalls >= 120 || wickets >= 10)) {

            innings = 2;
            legalBalls = 0;
            wickets = 0;
            currentInningsRuns = 0;
        }

        if (innings == 2 &&
                (legalBalls >= 120
                || wickets >= 10
                || currentInningsRuns > firstInningsRuns)) {

            completeMatch(match);
            predictionService.scoreCompletedMatch(match);

            return false;
        }

        Ball ball = createDelivery(
                match,
                innings,
                legalBalls,
                previousBalls.size() + 1L
        );

        ballRepository.saveAndFlush(ball);

        int updatedLegalBalls = legalBalls
                + (ball.isLegalDelivery() ? 1 : 0);

        int updatedRuns = currentInningsRuns
                + value(ball.getRuns())
                + value(ball.getExtras());

        int updatedWickets = wickets
                + (ball.isWicket() ? 1 : 0);

        if (innings == 2 &&
                (updatedRuns > firstInningsRuns
                || updatedLegalBalls >= 120
                || updatedWickets >= 10)) {

            completeMatch(match);
            predictionService.scoreCompletedMatch(match);
        }

        // Score predictions when the over or innings is complete.
        overPredictionService.scoreCompletedOver(match, ball);

        // Broadcast the delivery immediately.
        broadcaster.broadcast(match, ball);

        // Generate AI commentary asynchronously after commit.
        Long ballId = ball.getId();

        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        geminiCommentaryService.generateCommentary(ballId);
                    }
                }
        );

        return true;
    }

    private void completeMatch(Match match) {

        match.setStatus("COMPLETED");
        match.setCompletedAt(LocalDateTime.now());

        matchRepository.save(match);
    }

    private Ball createDelivery(
            Match match,
            int innings,
            int legalBalls,
            long eventSequence) {

        Ball ball = new Ball();

        ball.setMatch(match);
        ball.setInningsNumber(innings);
        ball.setEventSequence(eventSequence);

        ball.setOverNumber(legalBalls / 6);
        ball.setBallNumber((legalBalls % 6) + 1);

        ball.setBatter(
                innings == 1 ? "Indian Batter" : "Australian Batter");

        ball.setBowler(
                innings == 1 ? "Australian Bowler" : "Indian Bowler");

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
                createCommentary(runs, extras, wicket, extraType));

        return ball;
    }

    private String createCommentary(
            int runs,
            int extras,
            boolean wicket,
            String extraType) {

        if (wicket) {
            return "OUT! The batter has been dismissed!";
        }

        if ("WIDE".equals(extraType)) {
            return "Wide! One extra run.";
        }

        if ("NO_BALL".equals(extraType)) {
            return "No ball! One extra run.";
        }

        if (runs == 0) {
            return "Dot ball. Excellent bowling!";
        }

        if (runs == 4) {
            return "FOUR! Beautiful boundary!";
        }

        if (runs == 6) {
            return "SIX! Massive hit over the boundary!";
        }

        return runs + (runs == 1 ? " run taken." : " runs taken.");
    }

    private int value(Integer number) {
        return number == null ? 0 : number;
    }
}
