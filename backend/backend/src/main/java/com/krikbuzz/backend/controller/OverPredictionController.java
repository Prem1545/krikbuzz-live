
package com.krikbuzz.backend.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.krikbuzz.backend.dto.OverPredictionRequest;
import com.krikbuzz.backend.dto.OverPredictionResponse;
import com.krikbuzz.backend.dto.LeaderboardResponse;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.entity.User;
import com.krikbuzz.backend.service.CurrentUserService;
import com.krikbuzz.backend.service.MatchService;
import com.krikbuzz.backend.service.OverPredictionService;

@RestController
@RequestMapping("/api/matches/{matchId}")
public class OverPredictionController {

    private final OverPredictionService predictionService;
    private final MatchService matchService;
    private final CurrentUserService currentUserService;

    public OverPredictionController(
            OverPredictionService predictionService,
            MatchService matchService,
            CurrentUserService currentUserService) {
        this.predictionService = predictionService;
        this.matchService = matchService;
        this.currentUserService = currentUserService;
    }

    @PostMapping("/predictions")
    @ResponseStatus(HttpStatus.CREATED)
    public OverPredictionResponse createPrediction(
            @PathVariable String matchId,
            @RequestBody(required = false) OverPredictionRequest request) {

        if (request == null) {
            throw new IllegalArgumentException("Prediction details are required");
        }

        User user = currentUserService.requireCurrentUser();
        Match match = matchService.resolveMatch(matchId);
        return predictionService.createPrediction(
                match.getId(),
                request.getInnings(),
                request.getOver(),
                request.getBucket(),
                user);
    }

    @GetMapping("/predictions")
    public List<OverPredictionResponse> getPredictions(
            @PathVariable String matchId) {

        Match match = matchService.resolveMatch(matchId);
        return predictionService.getPredictions(match.getId());
    }

    @GetMapping("/leaderboard")
    public List<LeaderboardResponse> getLeaderboard(
            @PathVariable String matchId) {

        Match match = matchService.resolveMatch(matchId);
        return predictionService.getLeaderboard(match.getId());
    }
}
