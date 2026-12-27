
package com.krikbuzz.backend.controller;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.krikbuzz.backend.dto.AskMatchRequest;
import com.krikbuzz.backend.dto.AskMatchResponse;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.service.AskMatchService;
import com.krikbuzz.backend.service.MatchService;

@RestController
public class AskMatchController {

    private final AskMatchService askMatchService;
    private final MatchService matchService;

    public AskMatchController(
            AskMatchService askMatchService,
            MatchService matchService) {

        this.askMatchService = askMatchService;
        this.matchService = matchService;
    }

    // Existing endpoint: ask using match slug.
    @PostMapping("/api/ask/match/{slug}")
    public AskMatchResponse askMatchBySlug(
            @PathVariable String slug,
            @RequestBody(required = false) AskMatchRequest request) {

        String question = request == null ? null : request.question();
        return askMatchService.ask(slug, question);
    }

    // Challenge endpoint: ask using match ID or slug.
    @PostMapping("/api/matches/{id}/ask")
    public AskMatchResponse askMatchById(
            @PathVariable String id,
            @RequestBody(required = false) AskMatchRequest request) {

        Match match = matchService.resolveMatch(id);
        String question = request == null ? null : request.question();

        return askMatchService.ask(
                match.getSlug(),
                question
        );
    }
}
