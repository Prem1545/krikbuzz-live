package com.krikbuzz.backend.controller;

import java.util.List;

import org.springframework.web.bind.annotation.*;

import com.krikbuzz.backend.dto.PredictionRequest;
import com.krikbuzz.backend.dto.PredictionResponse;
import com.krikbuzz.backend.entity.User;
import com.krikbuzz.backend.service.CurrentUserService;
import com.krikbuzz.backend.service.PredictionService;

@RestController
@RequestMapping("/api/predictions")
public class PredictionController {

    private final PredictionService predictionService;
    private final CurrentUserService currentUserService;

    public PredictionController(
            PredictionService predictionService,
            CurrentUserService currentUserService) {
        this.predictionService = predictionService;
        this.currentUserService = currentUserService;
    }

    // Submit a match prediction
    @PostMapping
    public PredictionResponse createPrediction(
            @RequestBody PredictionRequest request) {

        User user = currentUserService.requireCurrentUser();
        return predictionService.createPrediction(
                request.getMatchId(),
                request.getPredictedWinner(),
                user
        );
    }

    // Get all predictions for a match
    @GetMapping("/match/{matchId}")
    public List<PredictionResponse> getPredictions(
            @PathVariable Long matchId) {

        return predictionService.getPredictions(matchId);
    }
}
