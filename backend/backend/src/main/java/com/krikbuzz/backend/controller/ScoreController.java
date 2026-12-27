
package com.krikbuzz.backend.controller;

import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.krikbuzz.backend.dto.MatchScore;
import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.service.BallService;

@RestController
@RequestMapping("/api/matches")
public class ScoreController {

    private final BallService ballService;

    public ScoreController(BallService ballService) {
        this.ballService = ballService;
    }

    @GetMapping("/{matchId}/score")
    public MatchScore getMatchScore(@PathVariable Long matchId) {
        return ballService.getMatchScore(matchId);
    }

    @GetMapping("/{matchId}/balls")
    public Map<String, List<Ball>> getBalls(
            @PathVariable Long matchId,
            @RequestParam(defaultValue = "0") Long since) {

        return Map.of(
                "balls",
                ballService.getBallsAfterSequence(matchId, since)
        );
    }
}
