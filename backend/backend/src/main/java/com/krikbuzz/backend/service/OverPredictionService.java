package com.krikbuzz.backend.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.krikbuzz.backend.dto.LeaderboardResponse;
import com.krikbuzz.backend.dto.OverPredictionResponse;
import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.entity.OverPrediction;
import com.krikbuzz.backend.entity.User;
import com.krikbuzz.backend.repository.BallRepository;
import com.krikbuzz.backend.repository.MatchRepository;
import com.krikbuzz.backend.repository.OverPredictionRepository;

@Service
public class OverPredictionService {

    private final OverPredictionRepository predictionRepository;
    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final GuestIdentityService guestIdentityService;

    public OverPredictionService(
            OverPredictionRepository predictionRepository,
            MatchRepository matchRepository,
            BallRepository ballRepository,
            GuestIdentityService guestIdentityService) {

        this.predictionRepository = predictionRepository;
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.guestIdentityService = guestIdentityService;
    }

    @Transactional
    public OverPredictionResponse createPrediction(
            Long matchId,
            Integer innings,
            Integer over,
            String bucket,
            String guestToken) {

        if (innings == null || over == null
                || innings < 1 || over < 0) {
            throw new IllegalArgumentException(
                    "Invalid innings or over");
        }

        String selectedBucket = normalizeBucket(bucket);

        User user = guestIdentityService.getGuestByToken(guestToken);

        Match match = matchRepository.findById(matchId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Match not found"));

        if (!"LIVE".equalsIgnoreCase(match.getStatus())) {
            throw new IllegalArgumentException(
                    "Predictions are closed for this match");
        }

        boolean alreadyPredicted = predictionRepository
                .findByMatch_IdAndUser_IdAndInningsNumberAndOverNumber(
                        matchId, user.getId(), innings, over)
                .isPresent();

        if (alreadyPredicted) {
            throw new IllegalArgumentException(
                    "You have already predicted this over");
        }

        List<Ball> balls =
                ballRepository.findByMatch_IdOrderByEventSequenceAsc(matchId);

        int[] target = getOpenOver(balls);

        if (target[0] == -1) {
            throw new IllegalArgumentException(
                    "This innings has ended. Predictions are closed.");
        }

        if (innings != target[0] || over != target[1]) {
            throw new IllegalArgumentException(
                    "Predictions are only open for innings "
                    + target[0] + ", over " + target[1]);
        }

        OverPrediction prediction = new OverPrediction();
        prediction.setMatch(match);
        prediction.setUser(user);
        prediction.setInningsNumber(innings);
        prediction.setOverNumber(over);
        prediction.setBucket(selectedBucket);

        OverPrediction saved =
                predictionRepository.save(prediction);

        return toResponse(saved);
    }

    private String normalizeBucket(String bucket) {

        if (bucket == null) {
            throw new IllegalArgumentException(
                    "Please select a run bucket");
        }

        String value = bucket.trim();

        if (value.equals("0-5")
                || value.equals("6-10")
                || value.equals("11+")) {
            return value;
        }

        throw new IllegalArgumentException(
                "Bucket must be 0-5, 6-10, or 11+");
    }

    /*
     * Backend over numbers are zero-based.
     *
     * Prediction window:
     * - Before the first delivery, Over 1 is open.
     * - While an over is in progress, the NEXT over is open.
     * - As soon as the first delivery of an over is recorded,
     *   predictions for that over are locked.
     * - At the start of the second innings, Over 1 is open.
     */
    private int[] getOpenOver(List<Ball> balls) {

        if (balls.isEmpty()) {
            return new int[] {1, 0};
        }

        Ball latestBall = balls.get(balls.size() - 1);

        int innings = latestBall.getInningsNumber();
        int latestOver = latestBall.getOverNumber();

        int legalBallsInInnings = 0;
        int wicketsInInnings = 0;

        for (Ball ball : balls) {

            if (ball.getInningsNumber() != innings) {
                continue;
            }

            if (ball.isLegalDelivery()) {
                legalBallsInInnings++;
            }

            if (ball.isWicket()) {
                wicketsInInnings++;
            }
        }

        boolean inningsEnded =
                legalBallsInInnings >= 120
                || wicketsInInnings >= 10;

        if (inningsEnded) {

            if (innings == 1) {
                return new int[] {2, 0};
            }

            return new int[] {-1, -1};
        }

        // The current over has started, so open the next over.
        return new int[] {
                innings,
                latestOver + 1
        };
    }

    /*
     * Scores predictions when the over or innings is complete.
     */
    @Transactional
    public void scoreCompletedOver(Match match, Ball latestBall) {

        int innings = latestBall.getInningsNumber();
        int over = latestBall.getOverNumber();

        List<Ball> allBalls =
                ballRepository.findByMatch_IdOrderByEventSequenceAsc(
                        match.getId());

        int legalBallsInOver = 0;
        int runsInOver = 0;

        int legalBallsInInnings = 0;
        int wicketsInInnings = 0;

        for (Ball ball : allBalls) {

            if (ball.getInningsNumber() == innings) {

                if (ball.isLegalDelivery()) {
                    legalBallsInInnings++;
                }

                if (ball.isWicket()) {
                    wicketsInInnings++;
                }

                if (ball.getOverNumber() == over) {

                    if (ball.isLegalDelivery()) {
                        legalBallsInOver++;
                    }

                    runsInOver += value(ball.getRuns())
                            + value(ball.getExtras());
                }
            }
        }

        boolean inningsEnded =
                legalBallsInInnings >= 120
                || wicketsInInnings >= 10;

        boolean overEnded =
                legalBallsInOver >= 6
                || inningsEnded
                || "COMPLETED".equalsIgnoreCase(
                        match.getStatus());

        if (!overEnded) {
            return;
        }

        List<OverPrediction> predictions =
                predictionRepository
                        .findByMatch_IdAndInningsNumberAndOverNumber(
                                match.getId(), innings, over);

        if (predictions.isEmpty()) {
            return;
        }

        String actualBucket = bucketForRuns(runsInOver);
        int actualIndex = bucketIndex(actualBucket);

        for (OverPrediction prediction : predictions) {

            if (prediction.isScored()) {
                continue;
            }

            int predictedIndex =
                    bucketIndex(prediction.getBucket());

            int difference =
                    Math.abs(predictedIndex - actualIndex);

            int awardedPoints =
                    difference == 0 ? 10
                    : difference == 1 ? 3
                    : 0;

            prediction.setPoints(awardedPoints);
            prediction.setScored(true);

            User user = prediction.getUser();

            user.setTotalPoints(
                    user.getTotalPoints() + awardedPoints);
        }

        predictionRepository.saveAll(predictions);
    }

    private String bucketForRuns(int runs) {

        if (runs <= 5) {
            return "0-5";
        }

        if (runs <= 10) {
            return "6-10";
        }

        return "11+";
    }

    private int bucketIndex(String bucket) {

        return switch (bucket) {
            case "0-5" -> 0;
            case "6-10" -> 1;
            case "11+" -> 2;
            default -> -1;
        };
    }

    private int value(Integer number) {
        return number == null ? 0 : number;
    }

    @Transactional(readOnly = true)
    public List<OverPredictionResponse> getPredictions(
            Long matchId) {

        return predictionRepository.findByMatch_Id(matchId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<LeaderboardResponse> getLeaderboard(
            Long matchId) {

        List<OverPrediction> predictions =
                predictionRepository.findByMatch_Id(matchId);

        Map<Long, User> users = new HashMap<>();
        Map<Long, Integer> points = new HashMap<>();

        for (OverPrediction prediction : predictions) {

            Long userId = prediction.getUser().getId();

            users.put(userId, prediction.getUser());

            points.merge(
                    userId,
                    prediction.getPoints(),
                    Integer::sum);
        }

        List<Long> rankedUserIds =
                new ArrayList<>(points.keySet());

        rankedUserIds.sort(
                Comparator.comparingInt(
                        (Long id) -> points.get(id)).reversed());

        List<LeaderboardResponse> result =
                new ArrayList<>();

        for (int i = 0; i < rankedUserIds.size(); i++) {

            Long userId = rankedUserIds.get(i);

            result.add(new LeaderboardResponse(
                    i + 1,
                    users.get(userId).getUsername(),
                    points.get(userId)));
        }

        return result;
    }

    @Transactional
    public void clearMatchPredictions(Long matchId) {
        predictionRepository.deleteByMatch_Id(matchId);
    }

    private OverPredictionResponse toResponse(
            OverPrediction prediction) {

        return new OverPredictionResponse(
                prediction.getId(),
                prediction.getUser().getUsername(),
                prediction.getInningsNumber(),
                prediction.getOverNumber(),
                prediction.getBucket(),
                prediction.getPoints(),
                prediction.isScored());
    }
}