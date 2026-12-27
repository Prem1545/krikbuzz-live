
package com.krikbuzz.backend.service;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.repository.MatchRepository;

@Service
public class MatchService {

    private final MatchRepository matchRepository;
    private final AtomicLong lastViewerSeenMs =
            new AtomicLong(System.currentTimeMillis());

    public MatchService(MatchRepository matchRepository) {
        this.matchRepository = matchRepository;
    }

    public void recordViewerActivity() {
        lastViewerSeenMs.set(System.currentTimeMillis());
    }

    public boolean hasActiveViewer(long windowMs) {
        return System.currentTimeMillis() - lastViewerSeenMs.get() <= windowMs;
    }

    @Transactional(readOnly = true)
    public List<Match> getAllMatches() {
        recordViewerActivity();
        return matchRepository.findAll();
    }

    @Transactional(readOnly = true)
    public Match getMatchById(Long id) {
        recordViewerActivity();
        return matchRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Match not found."));
    }

    @Transactional(readOnly = true)
    public Match resolveMatch(String idOrSlug) {
        recordViewerActivity();
        if (idOrSlug == null || idOrSlug.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Match identifier is required.");
        }

        String trimmed = idOrSlug.trim();

        if (trimmed.matches("\\d+")) {
            try {
                long id = Long.parseLong(trimmed);
                return matchRepository.findById(id)
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Match not found."));
            } catch (NumberFormatException ignored) {
                // Fall back to slug lookup if numeric value overflows Long.
            }
        }

        return matchRepository.findBySlugIgnoreCase(trimmed)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Match not found."));
    }

    @Transactional
    public Match createMatch(Match match) {
        return matchRepository.save(match);
    }

    @Transactional
    public Match saveMatch(Match match) {
        return matchRepository.save(match);
    }

    @Transactional
    public void deleteMatch(Long id) {
        Match match = matchRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Match not found."));

        matchRepository.delete(match);
    }
}
