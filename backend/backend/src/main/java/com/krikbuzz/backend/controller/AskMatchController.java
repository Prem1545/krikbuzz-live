
package com.krikbuzz.backend.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import com.krikbuzz.backend.dto.AskMatchRequest;
import com.krikbuzz.backend.dto.AskMatchResponse;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.repository.MatchRepository;
import com.krikbuzz.backend.service.AskMatchService;

@RestController
public class AskMatchController {

    private final AskMatchService askMatchService;
    private final MatchRepository matchRepository;

    public AskMatchController(
            AskMatchService askMatchService,
            MatchRepository matchRepository) {

        this.askMatchService = askMatchService;
        this.matchRepository = matchRepository;
    }

    // Existing endpoint: ask using match slug.
    @PostMapping("/api/ask/match/{slug}")
    public AskMatchResponse askMatchBySlug(
            @PathVariable String slug,
            @RequestBody AskMatchRequest request) {

        return askMatchService.ask(slug, request.question());
    }

    // Challenge endpoint: ask using match ID.
    @PostMapping("/api/matches/{id}/ask")
    public AskMatchResponse askMatchById(
            @PathVariable Long id,
            @RequestBody AskMatchRequest request) {

        Match match = matchRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Match not found."
                ));

        return askMatchService.ask(
                match.getSlug(),
                request.question()
        );
    }
}
