package com.krikbuzz.backend.service;

import java.util.HashMap;
import java.util.Map;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.krikbuzz.backend.dto.MatchScore;
import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.entity.Match;

@Service
public class LiveMatchBroadcaster {

    private final SimpMessagingTemplate messagingTemplate;
    private final BallService ballService;
    private final LiveWebSocketHub liveWebSocketHub;

    public LiveMatchBroadcaster(
            SimpMessagingTemplate messagingTemplate,
            BallService ballService,
            LiveWebSocketHub liveWebSocketHub) {

        this.messagingTemplate = messagingTemplate;
        this.ballService = ballService;
        this.liveWebSocketHub = liveWebSocketHub;
    }

    public void broadcastBall(Match match, Ball ball, MatchScore score) {
        Map<String, Object> update = buildStompUpdate(match, ball, score);

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            messagingTemplate.convertAndSend(
                                    "/topic/matches/" + match.getSlug(),
                                    (Object) update
                            );
                            liveWebSocketHub.broadcast(match, ball, score);
                        }
                    }
            );
        } else {
            messagingTemplate.convertAndSend(
                    "/topic/matches/" + match.getSlug(),
                    (Object) update
            );
            liveWebSocketHub.broadcast(match, ball, score);
        }
    }

    // Updates STOMP UI clients with async AI commentary without emitting
    // duplicate "ball" events on the native /ws stream.
    public void broadcastCommentaryUpdate(Match match, Ball ball) {
        MatchScore score = ballService.getMatchScore(match.getId());
        Map<String, Object> update = buildStompUpdate(match, ball, score);

        messagingTemplate.convertAndSend(
                "/topic/matches/" + match.getSlug(),
                (Object) update
        );
    }

    private Map<String, Object> buildStompUpdate(
            Match match,
            Ball ball,
            MatchScore score) {

        Map<String, Object> update = new HashMap<>();

        update.put("inningsNumber", score.getInningsNumber());
        update.put("totalRuns", score.getTotalRuns());
        update.put("wickets", score.getWickets());
        update.put("legalBalls", score.getLegalBalls());
        update.put("overs", score.getOvers());
        update.put("runRate", score.getRunRate());

        update.put("firstInningsRuns", score.getFirstInningsRuns());
        update.put("firstInningsWickets", score.getFirstInningsWickets());
        update.put("firstInningsLegalBalls", score.getFirstInningsLegalBalls());
        update.put("firstInningsOvers", score.getFirstInningsOvers());
        update.put("firstInningsRunRate", score.getFirstInningsRunRate());

        update.put("target", score.getTarget());
        update.put("runsRequired", score.getRunsRequired());
        update.put("ballsRemaining", score.getBallsRemaining());
        update.put("requiredRunRate", score.getRequiredRunRate());

        update.put("matchStatus", match.getStatus());
        update.put("matchResult", score.getMatchResult());
        update.put("inningsSummary", score.getInningsSummary());

        update.put("eventSequence", ball.getEventSequence());
        update.put("overNumber", ball.getOverNumber());
        update.put("ballNumber", ball.getBallNumber());
        update.put("batter", ball.getBatter());
        update.put("bowler", ball.getBowler());
        update.put("runs", ball.getRuns());
        update.put("extras", ball.getExtras());
        update.put("extraType", ball.getExtraType());
        update.put("wicket", ball.isWicket());
        update.put("wicketType", ball.getWicketType());
        update.put("legalDelivery", ball.isLegalDelivery());
        update.put("commentary", ball.getCommentary());

        return update;
    }
}
