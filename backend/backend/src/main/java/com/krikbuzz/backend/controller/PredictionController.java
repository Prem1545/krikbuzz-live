
package com.krikbuzz.backend.controller;

import java.util.List;

import org.springframework.web.bind.annotation.*;

import com.krikbuzz.backend.dto.PredictionRequest;
import com.krikbuzz.backend.dto.PredictionResponse;
import com.krikbuzz.backend.service.PredictionService;

@RestController
@RequestMapping("/api/predictions")
public class PredictionController {

    private final PredictionService predictionService;

    public PredictionController(PredictionService predictionService) {
        this.predictionService = predictionService;
    }

    // Submit a match prediction
    @PostMapping
    public PredictionResponse createPrediction(
            @RequestBody PredictionRequest request,
            @RequestHeader("X-Guest-Token") String guestToken) {

        return predictionService.createPrediction(
                request.getMatchId(),
                request.getPredictedWinner(),
                guestToken
        );
    }

    // Get all predictions for a match
    @GetMapping("/match/{matchId}")
    public List<PredictionResponse> getPredictions(
            @PathVariable Long matchId) {

        return predictionService.getPredictions(matchId);
    }
}
