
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
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.service.BallService;
import com.krikbuzz.backend.service.MatchService;

@RestController
@RequestMapping("/api/matches")
public class ScoreController {

    private final BallService ballService;
    private final MatchService matchService;

    public ScoreController(
            BallService ballService,
            MatchService matchService) {
        this.ballService = ballService;
        this.matchService = matchService;
    }

    @GetMapping("/{matchId}/score")
    public MatchScore getMatchScore(@PathVariable String matchId) {
        Match match = matchService.resolveMatch(matchId);
        return ballService.getMatchScore(match.getId());
    }

    @GetMapping("/{matchId}/balls")
    public Map<String, List<Ball>> getBalls(
            @PathVariable String matchId,
            @RequestParam(defaultValue = "0") Long since) {

        Match match = matchService.resolveMatch(matchId);
        return Map.of(
                "balls",
                ballService.getBallsAfterSequence(match.getId(), since)
        );
    }
}
