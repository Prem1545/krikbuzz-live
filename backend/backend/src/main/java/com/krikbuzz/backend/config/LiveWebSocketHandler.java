package com.krikbuzz.backend.config;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.service.LiveWebSocketHub;
import com.krikbuzz.backend.service.MatchService;

@Component
public class LiveWebSocketHandler extends TextWebSocketHandler {

    private final LiveWebSocketHub hub;
    private final MatchService matchService;

    public LiveWebSocketHandler(
            LiveWebSocketHub hub,
            MatchService matchService) {
        this.hub = hub;
        this.matchService = matchService;
    }

    @Override
    public void afterConnectionEstablished(
            WebSocketSession session) throws Exception {

        Map<String, String> parameters = getQueryParameters(session);

        try {
            String matchParam = parameters.getOrDefault("matchId", "").trim();
            long since = Long.parseLong(
                    parameters.getOrDefault("since", "0").trim()
            );

            if (matchParam.isEmpty() || since < 0) {
                session.close(CloseStatus.BAD_DATA);
                return;
            }

            Match match = matchService.resolveMatch(matchParam);
            hub.connect(session, match, since);

        } catch (Exception exception) {
            if (session.isOpen()) {
                session.close(CloseStatus.BAD_DATA);
            }
        }
    }

    @Override
    public void afterConnectionClosed(
            WebSocketSession session,
            CloseStatus status) {

        hub.disconnect(session);
    }

    @Override
    public void handleTransportError(
            WebSocketSession session,
            Throwable exception) throws Exception {

        hub.disconnect(session);

        if (session.isOpen()) {
            session.close(CloseStatus.SERVER_ERROR);
        }
    }

    private Map<String, String> getQueryParameters(
            WebSocketSession session) {

        Map<String, String> parameters = new HashMap<>();

        if (session.getUri() == null ||
                session.getUri().getQuery() == null) {
            return parameters;
        }

        String query = session.getUri().getQuery();

        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);

            String key = URLDecoder.decode(
                    parts[0],
                    StandardCharsets.UTF_8
            );

            String value = parts.length > 1
                    ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8)
                    : "";

            parameters.put(key, value);
        }

        return parameters;
    }
}