package com.krikbuzz.backend.service;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.backend.dto.MatchScore;
import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.entity.Match;

@Service
public class LiveWebSocketHub {

    private static final Logger logger =
            LoggerFactory.getLogger(LiveWebSocketHub.class);

    private static final int SEND_TIME_LIMIT_MS = 2000;
    private static final int SEND_BUFFER_LIMIT_BYTES = 512 * 1024;

    private final BallService ballService;
    private final ObjectMapper objectMapper;

    private final Map<Long, Set<ClientState>> sessions =
            new ConcurrentHashMap<>();

    public LiveWebSocketHub(
            BallService ballService,
            ObjectMapper objectMapper) {
        this.ballService = ballService;
        this.objectMapper = objectMapper;
    }

    public boolean hasActiveConnections() {
        return sessions.values().stream()
                .anyMatch(set -> !set.isEmpty());
    }

    public void connect(
            WebSocketSession rawSession,
            Match match,
            long since) throws IOException {

        Long matchId = match.getId();
        WebSocketSession safeSession = new ConcurrentWebSocketSessionDecorator(
                rawSession,
                SEND_TIME_LIMIT_MS,
                SEND_BUFFER_LIMIT_BYTES
        );

        ClientState state = new ClientState(rawSession.getId(), safeSession, rawSession, since);
        rawSession.getAttributes().put("matchId", matchId);
        rawSession.getAttributes().put("clientState", state);

        // Register before DB query so concurrent live broadcasts are buffered
        // in pendingLive and delivered strictly after replay.
        sessions.computeIfAbsent(matchId, id -> ConcurrentHashMap.newKeySet())
                .add(state);

        List<Ball> missedBalls = ballService.getBallsAfterSequence(matchId, since);
        MatchScore latestScore = missedBalls.isEmpty()
                ? null
                : ballService.getMatchScore(matchId);

        try {
            synchronized (state) {
                for (int i = 0; i < missedBalls.size(); i++) {
                    Ball ball = missedBalls.get(i);
                    long seq = ball.getEventSequence();
                    if (seq <= state.lastSentSeq) {
                        continue;
                    }
                    MatchScore scoreForPayload =
                            (i == missedBalls.size() - 1) ? latestScore : null;
                    String json = serializeBall(match, ball, scoreForPayload);
                    sendText(state, json);
                    state.lastSentSeq = seq;
                }

                while (!state.pendingLive.isEmpty()) {
                    PendingEvent event = state.pendingLive.poll();
                    if (event.seq > state.lastSentSeq) {
                        sendText(state, event.json);
                        state.lastSentSeq = event.seq;
                    }
                }

                state.replayDone = true;
            }
        } catch (Exception exception) {
            disconnect(rawSession);
            if (rawSession.isOpen()) {
                rawSession.close();
            }
        }
    }

    public void disconnect(WebSocketSession rawSession) {
        Object matchIdValue = rawSession.getAttributes().get("matchId");
        Object stateValue = rawSession.getAttributes().get("clientState");

        if (!(matchIdValue instanceof Long matchId)
                || !(stateValue instanceof ClientState state)) {
            return;
        }

        Set<ClientState> matchSessions = sessions.get(matchId);
        if (matchSessions != null) {
            matchSessions.remove(state);
            if (matchSessions.isEmpty()) {
                sessions.remove(matchId, matchSessions);
            }
        }
    }

    public void broadcast(Match match, Ball ball, MatchScore score) {
        Long matchId = match.getId();
        Set<ClientState> matchSessions = sessions.get(matchId);

        if (matchSessions == null || matchSessions.isEmpty()) {
            return;
        }

        String json;
        try {
            json = serializeBall(match, ball, score);
        } catch (IOException exception) {
            logger.error("Failed to serialize ball event {}", ball.getEventSequence(), exception);
            return;
        }

        long seq = ball.getEventSequence();

        for (ClientState state : matchSessions) {
            if (!state.rawSession.isOpen()) {
                matchSessions.remove(state);
                continue;
            }

            try {
                synchronized (state) {
                    if (!state.replayDone) {
                        state.pendingLive.add(new PendingEvent(seq, json));
                        continue;
                    }
                    if (seq <= state.lastSentSeq) {
                        continue;
                    }
                    sendText(state, json);
                    state.lastSentSeq = seq;
                }
            } catch (Exception exception) {
                matchSessions.remove(state);
                try {
                    if (state.rawSession.isOpen()) {
                        state.rawSession.close();
                    }
                } catch (IOException ignored) {
                    // Connection already closed.
                }
            }
        }
    }

    private void sendText(ClientState state, String json) throws IOException {
        if (!state.rawSession.isOpen()) {
            throw new IOException("WebSocket session closed");
        }
        state.safeSession.sendMessage(new TextMessage(json));
    }

    private String serializeBall(Match match, Ball ball, MatchScore score)
            throws IOException {

        Map<String, Object> message = new HashMap<>();

        message.put("type", "ball");
        message.put("seq", ball.getEventSequence());
        message.put("eventSequence", ball.getEventSequence());
        message.put("matchId", match.getId());
        message.put("matchSlug", match.getSlug());
        message.put("matchStatus", match.getStatus());
        message.put("teamA", match.getTeamA());
        message.put("teamB", match.getTeamB());
        message.put("inningsNumber", ball.getInningsNumber());
        message.put("overNumber", ball.getOverNumber());
        message.put("ballNumber", ball.getBallNumber());
        message.put("batter", ball.getBatter());
        message.put("bowler", ball.getBowler());
        message.put("runs", ball.getRuns());
        message.put("extras", ball.getExtras());
        message.put("extraType", ball.getExtraType());
        message.put("wicket", ball.isWicket());
        message.put("wicketType", ball.getWicketType());
        message.put("legalDelivery", ball.isLegalDelivery());
        message.put("commentary", ball.getCommentary());

        if (score != null) {
            message.put("score", score);
        }

        return objectMapper.writeValueAsString(message);
    }

    private record PendingEvent(long seq, String json) {
    }

    private static final class ClientState {
        final String sessionId;
        final WebSocketSession safeSession;
        final WebSocketSession rawSession;
        final Queue<PendingEvent> pendingLive = new ArrayDeque<>();
        boolean replayDone = false;
        long lastSentSeq = -1L;

        ClientState(
                String sessionId,
                WebSocketSession safeSession,
                WebSocketSession rawSession,
                long since) {
            this.sessionId = sessionId;
            this.safeSession = safeSession;
            this.rawSession = rawSession;
            this.lastSentSeq = since;
        }
    }
}
