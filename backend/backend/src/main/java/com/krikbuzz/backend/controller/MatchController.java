
package com.krikbuzz.backend.controller;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.service.DemoMatchSimulator;
import com.krikbuzz.backend.service.MatchService;

@RestController
@RequestMapping("/api/matches")
public class MatchController {

    private final MatchService matchService;
    private final DemoMatchSimulator demoMatchSimulator;

    public MatchController(
            MatchService matchService,
            DemoMatchSimulator demoMatchSimulator) {

        this.matchService = matchService;
        this.demoMatchSimulator = demoMatchSimulator;
    }

    @GetMapping
    public List<Match> getAllMatches() {
        return matchService.getAllMatches();
    }

    @GetMapping("/{id}")
    public Match getMatchById(@PathVariable Long id) {
        return matchService.getMatchById(id);
    }

    @PostMapping
    public Match saveMatch(@RequestBody Match match) {
        return matchService.saveMatch(match);
    }

    @PostMapping("/{id}/simulate")
    public ResponseEntity<Map<String, Object>> simulateMatch(
            @PathVariable Long id) {

        boolean deliveryCreated =
                demoMatchSimulator.simulateDelivery(id);

        if (!deliveryCreated) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of(
                            "status", "no_delivery",
                            "message",
                            "No delivery was generated. The match may be completed or awaiting reset."
                    ));
        }

        return ResponseEntity.ok(
                Map.of(
                        "status", "success",
                        "message", "A demo delivery was simulated successfully.",
                        "matchId", id
                )
        );
    }

    @DeleteMapping("/{id}")
    public String deleteMatch(@PathVariable Long id) {
        matchService.deleteMatch(id);
        return "Match deleted successfully!";
    }
}
