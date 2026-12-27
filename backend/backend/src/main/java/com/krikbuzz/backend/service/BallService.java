package com.krikbuzz.backend.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.krikbuzz.backend.dto.MatchScore;
import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.repository.BallRepository;
import com.krikbuzz.backend.repository.MatchRepository;

@Service
public class BallService {

    private final BallRepository ballRepository;
    private final MatchRepository matchRepository;

    public BallService(
            BallRepository ballRepository,
            MatchRepository matchRepository) {
        this.ballRepository = ballRepository;
        this.matchRepository = matchRepository;
    }

    @Transactional(readOnly = true)
    public MatchScore getMatchScore(Long matchId) {
        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Match not found."));

        List<Ball> balls =
                ballRepository.findCycleBalls(matchId, match.effectiveCycle());

        return getMatchScore(match, balls);
    }

    public MatchScore getMatchScore(List<Ball> balls) {
        return getMatchScore(null, balls);
    }

    public MatchScore getMatchScore(Match match, List<Ball> balls) {

        String matchStatus = match != null ? match.getStatus() : null;
        String inningsSummary = match != null ? match.getInningsSummary() : null;

        if (balls.isEmpty()) {
            return new MatchScore(1, 0, 0, 0, 0, 0, 0, matchStatus, null, inningsSummary);
        }

        int currentInnings = balls.get(balls.size() - 1)
                .getInningsNumber();

        int totalRuns = 0;
        int wickets = 0;
        int legalBalls = 0;

        int firstInningsRuns = 0;
        int firstInningsWickets = 0;
        int firstInningsLegalBalls = 0;

        for (Ball ball : balls) {

            int runs = value(ball.getRuns());
            int extras = value(ball.getExtras());

            int deliveryRuns = runs + extras;

            if (ball.getInningsNumber() == 1) {
                firstInningsRuns += deliveryRuns;

                if (ball.isWicket()) {
                    firstInningsWickets++;
                }

                if (ball.isLegalDelivery()) {
                    firstInningsLegalBalls++;
                }
            }

            if (ball.getInningsNumber() == currentInnings) {
                totalRuns += deliveryRuns;

                if (ball.isWicket()) {
                    wickets++;
                }

                if (ball.isLegalDelivery()) {
                    legalBalls++;
                }
            }
        }

        String matchResult = resolveMatchResult(
                match,
                currentInnings,
                totalRuns,
                wickets,
                firstInningsRuns
        );

        return new MatchScore(
                currentInnings,
                totalRuns,
                wickets,
                legalBalls,
                firstInningsRuns,
                firstInningsWickets,
                firstInningsLegalBalls,
                matchStatus,
                matchResult,
                inningsSummary
        );
    }

    private String resolveMatchResult(
            Match match,
            int currentInnings,
            int secondInningsRuns,
            int secondInningsWickets,
            int firstInningsRuns) {

        if (match == null
                || !"COMPLETED".equalsIgnoreCase(match.getStatus())
                || currentInnings != 2) {
            return null;
        }

        String teamA = match.getTeamA() != null ? match.getTeamA() : "Team A";
        String teamB = match.getTeamB() != null ? match.getTeamB() : "Team B";
        int target = firstInningsRuns + 1;

        if (secondInningsRuns >= target) {
            return teamB + " won by " + Math.max(1, 10 - secondInningsWickets) + " wickets";
        }

        if (secondInningsRuns == firstInningsRuns) {
            return "Match tied";
        }

        return teamA + " won by " + (firstInningsRuns - secondInningsRuns) + " runs";
    }

    @Transactional(readOnly = true)
    public List<Ball> getRecentBalls(Long matchId) {

        List<Ball> recentBalls =
                ballRepository.findTop10ByMatch_IdOrderByEventSequenceDesc(
                        matchId);

        return reverseBalls(recentBalls);
    }

    public List<Ball> getRecentBalls(List<Ball> allBalls) {

        int start = Math.max(0, allBalls.size() - 10);

        return new ArrayList<>(
                allBalls.subList(start, allBalls.size()));
    }

    @Transactional(readOnly = true)
    public List<Ball> getBallsAfterSequence(Long matchId, Long since) {

        return ballRepository
                .findByMatch_IdAndEventSequenceGreaterThanOrderByEventSequenceAsc(
                        matchId, since);
    }

    private List<Ball> reverseBalls(List<Ball> balls) {

        List<Ball> chronologicalBalls = new ArrayList<>(balls);

        Collections.reverse(chronologicalBalls);

        return chronologicalBalls;
    }

    private int value(Integer number) {
        return number == null ? 0 : number;
    }
}
