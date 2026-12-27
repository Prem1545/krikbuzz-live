package com.krikbuzz.backend.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.krikbuzz.backend.dto.LeaderboardResponse;
import com.krikbuzz.backend.dto.PredictionResponse;
import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.entity.Prediction;
import com.krikbuzz.backend.entity.User;
import com.krikbuzz.backend.repository.BallRepository;
import com.krikbuzz.backend.repository.MatchRepository;
import com.krikbuzz.backend.repository.PredictionRepository;
import com.krikbuzz.backend.repository.UserRepository;

@Service
public class PredictionService {

    private static final int CORRECT_PREDICTION_POINTS = 10;

    private final PredictionRepository predictionRepository;
    private final MatchRepository matchRepository;
    private final UserRepository userRepository;
    private final BallRepository ballRepository;
    private final GuestIdentityService guestIdentityService;

    public PredictionService(
            PredictionRepository predictionRepository,
            MatchRepository matchRepository,
            UserRepository userRepository,
            BallRepository ballRepository,
            GuestIdentityService guestIdentityService) {

        this.predictionRepository = predictionRepository;
        this.matchRepository = matchRepository;
        this.userRepository = userRepository;
        this.ballRepository = ballRepository;
        this.guestIdentityService = guestIdentityService;
    }

    @Transactional
    public PredictionResponse createPrediction(
            Long matchId,
            String predictedWinner,
            String guestToken) {

        User user = guestIdentityService.getGuestByToken(guestToken);

        Match match = matchRepository.findById(matchId)
                .orElseThrow(() ->
                        new IllegalArgumentException("Match not found"));

        if (match.getStatus() == null
                || !match.getStatus().equalsIgnoreCase("LIVE")) {
            throw new IllegalArgumentException(
                    "Predictions are closed for this match");
        }

        if (predictedWinner == null
                || predictedWinner.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Please select a team");
        }

        String selectedTeam = predictedWinner.trim();

        if (selectedTeam.equalsIgnoreCase(match.getTeamA())) {
            selectedTeam = match.getTeamA();
        } else if (selectedTeam.equalsIgnoreCase(match.getTeamB())) {
            selectedTeam = match.getTeamB();
        } else {
            throw new IllegalArgumentException(
                    "Please select one of the playing teams");
        }

        boolean alreadyPredicted = predictionRepository
                .findByMatch_IdAndUser_Id(matchId, user.getId())
                .isPresent();

        if (alreadyPredicted) {
            throw new IllegalArgumentException(
                    "You have already submitted your prediction");
        }

        Prediction prediction = new Prediction();
        prediction.setMatch(match);
        prediction.setUser(user);
        prediction.setPredictedWinner(selectedTeam);
        prediction.setPoints(0);

        Prediction savedPrediction =
                predictionRepository.save(prediction);

        return new PredictionResponse(
                savedPrediction.getId(),
                user.getUsername(),
                savedPrediction.getPredictedWinner(),
                savedPrediction.getPoints()
        );
    }

    @Transactional(readOnly = true)
    public List<PredictionResponse> getPredictions(Long matchId) {

        return predictionRepository.findByMatch_Id(matchId)
                .stream()
                .map(prediction -> new PredictionResponse(
                        prediction.getId(),
                        prediction.getUser().getUsername(),
                        prediction.getPredictedWinner(),
                        prediction.getPoints()
                ))
                .toList();
    }

    @Transactional
    public void scoreCompletedMatch(Match match) {

        if (match.isScoringCompleted()) {
            return;
        }

        List<Ball> balls =
                ballRepository.findByMatch_IdOrderByEventSequenceAsc(
                        match.getId());

        int firstInningsRuns = 0;
        int secondInningsRuns = 0;

        for (Ball ball : balls) {

            int runs = (ball.getRuns() == null ? 0 : ball.getRuns())
                    + (ball.getExtras() == null ? 0 : ball.getExtras());

            if (Integer.valueOf(1).equals(ball.getInningsNumber())) {
                firstInningsRuns += runs;
            } else if (Integer.valueOf(2).equals(
                    ball.getInningsNumber())) {
                secondInningsRuns += runs;
            }
        }

        // A tied match awards no winner points.
        if (firstInningsRuns == secondInningsRuns) {
            match.setScoringCompleted(true);
            matchRepository.save(match);
            return;
        }

        String winningTeam = secondInningsRuns > firstInningsRuns
                ? match.getTeamB()
                : match.getTeamA();

        List<Prediction> predictions =
                predictionRepository.findByMatch_Id(match.getId());

        for (Prediction prediction : predictions) {

            if (prediction.getPredictedWinner()
                    .equalsIgnoreCase(winningTeam)) {

                prediction.setPoints(CORRECT_PREDICTION_POINTS);

                User user = prediction.getUser();

                user.setTotalPoints(
                        user.getTotalPoints()
                                + CORRECT_PREDICTION_POINTS);

                userRepository.save(user);
            }
        }

        predictionRepository.saveAll(predictions);

        match.setScoringCompleted(true);
        matchRepository.save(match);
    }

    @Transactional
    public void clearMatchPredictions(Long matchId) {
        predictionRepository.deleteByMatch_Id(matchId);
    }

    @Transactional(readOnly = true)
    public List<LeaderboardResponse> getLeaderboard() {

        List<User> users =
                userRepository.findTop10ByOrderByTotalPointsDesc();

        return java.util.stream.IntStream.range(0, users.size())
                .mapToObj(index -> {
                    User user = users.get(index);

                    return new LeaderboardResponse(
                            index + 1,
                            user.getUsername(),
                            user.getTotalPoints()
                    );
                })
                .toList();
    }
}