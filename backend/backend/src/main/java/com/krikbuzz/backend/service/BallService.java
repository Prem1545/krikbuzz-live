
package com.krikbuzz.backend.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.krikbuzz.backend.dto.MatchScore;
import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.repository.BallRepository;

@Service
public class BallService {

    private final BallRepository ballRepository;

    public BallService(BallRepository ballRepository) {
        this.ballRepository = ballRepository;
    }

    @Transactional(readOnly = true)
    public MatchScore getMatchScore(Long matchId) {

        List<Ball> balls =
                ballRepository.findByMatch_IdOrderByEventSequenceAsc(
                        matchId);

        return getMatchScore(balls);
    }

    public MatchScore getMatchScore(List<Ball> balls) {

        if (balls.isEmpty()) {
            return new MatchScore(1, 0, 0, 0, 0, 0, 0);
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

        return new MatchScore(
                currentInnings,
                totalRuns,
                wickets,
                legalBalls,
                firstInningsRuns,
                firstInningsWickets,
                firstInningsLegalBalls
        );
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
