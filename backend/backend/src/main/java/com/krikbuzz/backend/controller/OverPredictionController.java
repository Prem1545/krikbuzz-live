
package com.krikbuzz.backend.controller;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.krikbuzz.backend.dto.OverPredictionRequest;
import com.krikbuzz.backend.dto.OverPredictionResponse;
import com.krikbuzz.backend.dto.LeaderboardResponse;
import com.krikbuzz.backend.service.OverPredictionService;

@RestController
@RequestMapping("/api/matches/{matchId}")
public class OverPredictionController {

    private final OverPredictionService predictionService;

    public OverPredictionController(OverPredictionService predictionService) {
        this.predictionService = predictionService;
    }

    @PostMapping("/predictions")
    public OverPredictionResponse createPrediction(
            @PathVariable Long matchId,
            @RequestBody OverPredictionRequest request,
            @RequestHeader("X-Guest-Token") String guestToken) {

        return predictionService.createPrediction(
                matchId,
                request.getInnings(),
                request.getOver(),
                request.getBucket(),
                guestToken);
    }

    @GetMapping("/predictions")
    public List<OverPredictionResponse> getPredictions(
            @PathVariable Long matchId) {

        return predictionService.getPredictions(matchId);
    }

    @GetMapping("/leaderboard")
    public List<LeaderboardResponse> getLeaderboard(
            @PathVariable Long matchId) {

        return predictionService.getLeaderboard(matchId);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleIllegalArgument(
            IllegalArgumentException exception) {

        String message = exception.getMessage();

        boolean duplicate = message != null
                && message.toLowerCase().contains("already predicted");

        HttpStatus status = duplicate
                ? HttpStatus.CONFLICT
                : HttpStatus.BAD_REQUEST;

        return ResponseEntity.status(status)
                .body(Map.of(
                        "error",
                        message == null ? "Invalid request" : message));
    }
}
