package com.krikbuzz.backend.service;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.backend.entity.Ball;

@Service
public class LiveWebSocketHub {

    private final BallService ballService;
    private final ObjectMapper objectMapper;

    private final Map<Long, Set<WebSocketSession>> sessions =
            new ConcurrentHashMap<>();

    private final Map<Long, Object> locks =
            new ConcurrentHashMap<>();

    public LiveWebSocketHub(
            BallService ballService,
            ObjectMapper objectMapper) {
        this.ballService = ballService;
        this.objectMapper = objectMapper;
    }

    public void connect(
            WebSocketSession session,
            Long matchId,
            Long since) throws IOException {

        Object lock = locks.computeIfAbsent(matchId, id -> new Object());

        synchronized (lock) {
            sessions.computeIfAbsent(
                    matchId,
                    id -> ConcurrentHashMap.newKeySet()
            ).add(session);

            session.getAttributes().put("matchId", matchId);

            // Replay all stored deliveries after the client's last sequence.
            for (Ball ball : ballService.getBallsAfterSequence(matchId, since)) {
                sendBall(session, ball);
            }
        }
    }

    public void disconnect(WebSocketSession session) {

        Object matchIdValue = session.getAttributes().get("matchId");

        if (!(matchIdValue instanceof Long matchId)) {
            return;
        }

        Set<WebSocketSession> matchSessions = sessions.get(matchId);

        if (matchSessions != null) {
            matchSessions.remove(session);

            if (matchSessions.isEmpty()) {
                sessions.remove(matchId, matchSessions);
            }
        }
    }

    public void broadcast(Ball ball) {

        Long matchId = ball.getMatch().getId();

        Object lock = locks.computeIfAbsent(matchId, id -> new Object());

        synchronized (lock) {
            Set<WebSocketSession> matchSessions = sessions.get(matchId);

            if (matchSessions == null || matchSessions.isEmpty()) {
                return;
            }

            for (WebSocketSession session : matchSessions) {
                try {
                    sendBall(session, ball);
                } catch (IOException exception) {
                    matchSessions.remove(session);

                    try {
                        session.close();
                    } catch (IOException ignored) {
                        // Connection is already unavailable.
                    }
                }
            }
        }
    }

    private void sendBall(
            WebSocketSession session,
            Ball ball) throws IOException {

        if (!session.isOpen()) {
            disconnect(session);
            return;
        }

        Map<String, Object> message = new HashMap<>();

        message.put("type", "ball");
        message.put("seq", ball.getEventSequence());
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

        synchronized (session) {
            session.sendMessage(
                    new TextMessage(objectMapper.writeValueAsString(message))
            );
        }
    }
}