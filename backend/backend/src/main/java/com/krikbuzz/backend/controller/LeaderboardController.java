package com.krikbuzz.backend.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.krikbuzz.backend.dto.LeaderboardResponse;
import com.krikbuzz.backend.service.PredictionService;

@RestController
@RequestMapping("/api/leaderboard")
public class LeaderboardController {

    private final PredictionService predictionService;

    public LeaderboardController(
            PredictionService predictionService) {
        this.predictionService = predictionService;
    }

    @GetMapping
    public List<LeaderboardResponse> getLeaderboard() {
        return predictionService.getLeaderboard();
    }
}