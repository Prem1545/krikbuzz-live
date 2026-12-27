package com.krikbuzz.backend.service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.krikbuzz.backend.dto.LeaderboardResponse;
import com.krikbuzz.backend.dto.OverPredictionResponse;
import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.entity.FanMatchScore;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.entity.OverPrediction;
import com.krikbuzz.backend.entity.User;
import com.krikbuzz.backend.repository.BallRepository;
import com.krikbuzz.backend.repository.FanMatchScoreRepository;
import com.krikbuzz.backend.repository.MatchRepository;
import com.krikbuzz.backend.repository.OverPredictionRepository;
import com.krikbuzz.backend.repository.UserRepository;

@Service
public class OverPredictionService {

    private static final int MAX_OVERS_PER_INNINGS = 20;

    private final OverPredictionRepository predictionRepository;
    private final MatchRepository matchRepository;
    private final BallRepository ballRepository;
    private final UserRepository userRepository;
    private final FanMatchScoreRepository fanMatchScoreRepository;
    private final MatchLockRegistry matchLockRegistry;
    private final TransactionTemplate transactionTemplate;

    public OverPredictionService(
            OverPredictionRepository predictionRepository,
            MatchRepository matchRepository,
            BallRepository ballRepository,
            UserRepository userRepository,
            FanMatchScoreRepository fanMatchScoreRepository,
            MatchLockRegistry matchLockRegistry,
            PlatformTransactionManager transactionManager) {

        this.predictionRepository = predictionRepository;
        this.matchRepository = matchRepository;
        this.ballRepository = ballRepository;
        this.userRepository = userRepository;
        this.fanMatchScoreRepository = fanMatchScoreRepository;
        this.matchLockRegistry = matchLockRegistry;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public OverPredictionResponse createPrediction(
            Long matchId,
            Integer innings,
            Integer over,
            String bucket,
            User user) {

        if (innings == null || over == null
                || innings < 1 || innings > 2
                || over < 0 || over >= MAX_OVERS_PER_INNINGS) {
            throw new IllegalArgumentException(
                    "Invalid innings or over");
        }

        String selectedBucket = normalizeBucket(bucket);

        ReentrantLock lock = matchLockRegistry.lockFor(matchId);
        lock.lock();
        try {
            return transactionTemplate.execute(status ->
                    createPredictionInTransaction(
                            matchId, innings, over, selectedBucket, user));
        } finally {
            lock.unlock();
        }
    }

    private OverPredictionResponse createPredictionInTransaction(
            Long matchId,
            Integer innings,
            Integer over,
            String selectedBucket,
            User user) {

        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Match not found."));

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
                ballRepository.findCycleBalls(matchId, match.effectiveCycle());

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

        OverPrediction saved = predictionRepository.save(prediction);

        // Ensure participant exists on the persistent match leaderboard.
        fanMatchScoreRepository.findByMatch_IdAndUser_Id(matchId, user.getId())
                .orElseGet(() -> {
                    FanMatchScore entry = new FanMatchScore();
                    entry.setMatch(match);
                    entry.setUser(user);
                    entry.setPoints(0);
                    return fanMatchScoreRepository.save(entry);
                });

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
     * Backend over numbers are zero-based (0..19).
     *
     * Prediction window:
     * - Before the first delivery, Innings 1 Over 0 is open.
     * - While an over (<19) is in progress, the NEXT over in that innings is open.
     * - While the 20th over (over 19) of Innings 1 is in progress or Innings 1
     *   has ended, Innings 2 Over 0 is open.
     * - Once the 20th over (over 19) of Innings 2 starts or Innings 2 ends,
     *   predictions are closed.
     */
    int[] getOpenOver(List<Ball> balls) {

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

        if (innings == 1) {
            if (inningsEnded || latestOver >= MAX_OVERS_PER_INNINGS - 1) {
                return new int[] {2, 0};
            }
            return new int[] {1, latestOver + 1};
        }

        if (inningsEnded || latestOver >= MAX_OVERS_PER_INNINGS - 1) {
            return new int[] {-1, -1};
        }

        return new int[] {2, latestOver + 1};
    }

    @Transactional
    public void scoreCompletedOver(Match match, Ball latestBall) {
        List<Ball> cycleBalls = ballRepository.findCycleBalls(
                match.getId(), match.effectiveCycle());
        scoreCompletedOver(match, latestBall, cycleBalls);
    }

    /*
     * Scores predictions when the over, innings, or match is complete.
     */
    @Transactional
    public void scoreCompletedOver(
            Match match,
            Ball latestBall,
            List<Ball> cycleBalls) {

        int innings = latestBall.getInningsNumber();
        int over = latestBall.getOverNumber();

        int legalBallsInOver = 0;
        int runsInOver = 0;

        int legalBallsInInnings = 0;
        int wicketsInInnings = 0;

        for (Ball ball : cycleBalls) {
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
                || "COMPLETED".equalsIgnoreCase(match.getStatus());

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

            int predictedIndex = bucketIndex(prediction.getBucket());
            int difference = Math.abs(predictedIndex - actualIndex);

            int awardedPoints =
                    difference == 0 ? 10
                    : difference == 1 ? 3
                    : 0;

            prediction.setPoints(awardedPoints);
            prediction.setScored(true);

            User user = prediction.getUser();
            if (awardedPoints > 0) {
                user.setTotalPoints(user.getTotalPoints() + awardedPoints);
                userRepository.save(user);
            }

            FanMatchScore matchScore = fanMatchScoreRepository
                    .findByMatch_IdAndUser_Id(match.getId(), user.getId())
                    .orElseGet(() -> {
                        FanMatchScore entry = new FanMatchScore();
                        entry.setMatch(match);
                        entry.setUser(user);
                        entry.setPoints(0);
                        return entry;
                    });
            matchScore.setPoints(matchScore.getPoints() + awardedPoints);
            fanMatchScoreRepository.save(matchScore);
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
    public List<OverPredictionResponse> getPredictions(Long matchId) {
        if (!matchRepository.existsById(matchId)) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Match not found.");
        }

        return predictionRepository.findByMatch_Id(matchId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<LeaderboardResponse> getLeaderboard(Long matchId) {
        if (!matchRepository.existsById(matchId)) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Match not found.");
        }

        List<FanMatchScore> scores =
                fanMatchScoreRepository.findLeaderboardByMatchId(matchId);

        List<LeaderboardResponse> result = new ArrayList<>(scores.size());
        for (int i = 0; i < scores.size(); i++) {
            FanMatchScore entry = scores.get(i);
            result.add(new LeaderboardResponse(
                    i + 1,
                    entry.getUser().getUsername(),
                    entry.getPoints()));
        }

        return result;
    }

    @Transactional
    public void clearMatchPredictions(Long matchId) {
        predictionRepository.deleteByMatch_Id(matchId);
    }

    private OverPredictionResponse toResponse(OverPrediction prediction) {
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
