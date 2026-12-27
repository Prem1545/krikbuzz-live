package com.krikbuzz.backend.service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.repository.BallRepository;
import com.krikbuzz.backend.repository.MatchRepository;

@Service
public class GeminiCommentaryService {

    private static final Logger logger =
            LoggerFactory.getLogger(GeminiCommentaryService.class);

    private static final String GROQ_URL =
            "https://api.groq.com/openai/v1/chat/completions";

    // Reserve high-capacity openai/gpt-oss-120b for AskMatch, moderation, and innings summaries;
    // keep high-frequency per-ball commentary on openai/gpt-oss-20b.
    private static final List<String> MODELS = List.of(
            "openai/gpt-oss-20b"
    );

    private static final long MIN_COOLDOWN_MS = 45_000L;
    private static final long MAX_COOLDOWN_MS = 900_000L;
    private static final long VIEWER_ACTIVITY_WINDOW_MS = 180_000L;

    private final BallRepository ballRepository;
    private final MatchRepository matchRepository;
    private final LiveMatchBroadcaster broadcaster;
    private final LiveWebSocketHub liveWebSocketHub;
    private final MatchService matchService;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String configuredApiKey;
    private final boolean commentaryEnabled;
    private final AtomicLong rateLimitedUntilMs = new AtomicLong(0L);

    @Autowired
    public GeminiCommentaryService(
            BallRepository ballRepository,
            MatchRepository matchRepository,
            LiveMatchBroadcaster broadcaster,
            ObjectMapper objectMapper,
            @Value("${groq.api-key:${GROQ_API_KEY:}}") String configuredApiKey,
            @Value("${ENABLE_AI_COMMENTARY:true}") boolean commentaryEnabled,
            LiveWebSocketHub liveWebSocketHub,
            MatchService matchService) {

        this.ballRepository = ballRepository;
        this.matchRepository = matchRepository;
        this.broadcaster = broadcaster;
        this.liveWebSocketHub = liveWebSocketHub;
        this.matchService = matchService;
        this.objectMapper = objectMapper;
        this.configuredApiKey = configuredApiKey;
        this.commentaryEnabled = commentaryEnabled;

        SimpleClientHttpRequestFactory requestFactory =
                new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(10));

        this.restClient = RestClient.builder()
                .baseUrl(GROQ_URL)
                .requestFactory(requestFactory)
                .build();
    }

    public GeminiCommentaryService(
            BallRepository ballRepository,
            MatchRepository matchRepository,
            LiveMatchBroadcaster broadcaster,
            ObjectMapper objectMapper,
            String configuredApiKey,
            boolean commentaryEnabled) {
        this(
                ballRepository,
                matchRepository,
                broadcaster,
                objectMapper,
                configuredApiKey,
                commentaryEnabled,
                null,
                null
        );
    }

    @Async("taskExecutor")
    public void generateCommentary(Long ballId) {

        if (!commentaryEnabled) {
            return;
        }

        if (!hasActiveAudience()) {
            return;
        }

        long now = System.currentTimeMillis();
        if (now < rateLimitedUntilMs.get()) {
            return;
        }

        String apiKey = resolveApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            logger.debug("GROQ_API_KEY unavailable; retaining fallback commentary for ball {}.", ballId);
            return;
        }

        Optional<Ball> optionalBall = ballRepository.findByIdWithMatch(ballId);
        if (optionalBall.isEmpty()) {
            return;
        }

        Ball ball = optionalBall.get();

        String prompt = """
                Act as a professional T20 cricket commentator.
                Write exactly ONE short, exciting commentary sentence.
                Maximum 25 words.
                Use only the supplied facts. Do not invent player names or details.
                Return only the commentary sentence.

                Innings: %d
                Over: %d.%d
                Batter: %s
                Bowler: %s
                Runs: %d
                Extras: %d
                Extra type: %s
                Wicket: %s
                Wicket type: %s
                """.formatted(
                ball.getInningsNumber(),
                ball.getOverNumber(),
                ball.getBallNumber(),
                ball.getBatter(),
                ball.getBowler(),
                value(ball.getRuns()),
                value(ball.getExtras()),
                ball.getExtraType() == null
                        ? "None" : ball.getExtraType(),
                ball.isWicket(),
                ball.getWicketType() == null
                        ? "None" : ball.getWicketType()
        );

        Long eventSequence = ball.getEventSequence();
        boolean sawRateLimit = false;
        long cooldownMs = MIN_COOLDOWN_MS;

        for (String model : MODELS) {
            try {
                String commentary = callGroqModel(model, prompt, 300, 0.7, apiKey);
                if (commentary.isBlank()) {
                    continue;
                }

                if (commentary.length() > 500) {
                    commentary = commentary.substring(0, 500);
                }

                int updatedRows = ballRepository.updateCommentary(ballId, commentary);
                if (updatedRows == 0) {
                    return;
                }

                Optional<Ball> updatedBall = ballRepository.findByIdWithMatch(ballId);
                if (updatedBall.isEmpty()) {
                    return;
                }

                broadcaster.broadcastCommentaryUpdate(
                        updatedBall.get().getMatch(),
                        updatedBall.get()
                );

                logger.info(
                        "Groq AI commentary generated ({}). Sequence: {}",
                        model,
                        eventSequence
                );
                return;

            } catch (HttpClientErrorException exception) {
                int code = exception.getStatusCode().value();
                if (code == 429) {
                    sawRateLimit = true;
                    cooldownMs = Math.max(cooldownMs, parseRetryAfterMs(exception.getResponseHeaders()));
                    logger.debug("Commentary model {} rate-limited (HTTP 429).", model);
                    continue;
                }
                if (code == 403 || code == 404) {
                    logger.debug("Commentary model {} unavailable (HTTP {}); trying fallback.", model, code);
                    continue;
                }
                logger.warn("Groq commentary HTTP {} for ball {}: {}", code, ballId, exception.getMessage());
                return;

            } catch (Exception exception) {
                logger.warn(
                        "Groq commentary failed for ball {} (keeping fallback): {}",
                        ballId,
                        exception.getMessage()
                );
                return;
            }
        }

        if (sawRateLimit) {
            rateLimitedUntilMs.set(System.currentTimeMillis() + cooldownMs);
            logger.warn(
                    "Groq commentary rate-limited for ball {}. Cooling down for {}s.",
                    ballId,
                    cooldownMs / 1000
            );
        }
    }

    private boolean hasActiveAudience() {
        if (liveWebSocketHub != null && liveWebSocketHub.hasActiveConnections()) {
            return true;
        }
        return matchService == null || matchService.hasActiveViewer(VIEWER_ACTIVITY_WINDOW_MS);
    }

    private long parseRetryAfterMs(HttpHeaders headers) {
        if (headers == null) {
            return MIN_COOLDOWN_MS;
        }
        String raw = headers.getFirst("Retry-After");
        if (raw == null || raw.isBlank()) {
            return MIN_COOLDOWN_MS;
        }
        try {
            long seconds = Long.parseLong(raw.trim());
            long ms = seconds * 1000L;
            return Math.max(MIN_COOLDOWN_MS, Math.min(MAX_COOLDOWN_MS, ms));
        } catch (NumberFormatException ignored) {
            return MIN_COOLDOWN_MS;
        }
    }

    @Async("taskExecutor")
    public void generateInningsSummary(Long matchId, int inningsNumber, int cycle) {
        Match match = matchRepository.findById(matchId).orElse(null);
        if (match == null) {
            return;
        }

        List<Ball> cycleBalls = ballRepository.findCycleBalls(matchId, cycle);
        List<Ball> innBalls = cycleBalls.stream()
                .filter(b -> Integer.valueOf(inningsNumber).equals(b.getInningsNumber()))
                .toList();

        if (innBalls.isEmpty()) {
            return;
        }

        String fallback = buildDeterministicInningsSummary(match, inningsNumber, innBalls);
        String apiKey = resolveApiKey();

        if (!commentaryEnabled || apiKey == null || apiKey.isBlank()) {
            matchRepository.updateInningsSummary(matchId, cycle, fallback);
            return;
        }

        String prompt = """
                Summarize this completed cricket innings with exactly 3 concise bullet highlights.
                Use ONLY the supplied facts. Do not invent any player or stat.

                %s
                """.formatted(fallback);

        for (String model : List.of("openai/gpt-oss-120b", "openai/gpt-oss-20b")) {
            try {
                String aiSummary = callGroqModel(model, prompt, 300, 0.3, apiKey);
                if (!aiSummary.isBlank()) {
                    String capped = aiSummary.length() > 1150
                            ? aiSummary.substring(0, 1150)
                            : aiSummary;
                    matchRepository.updateInningsSummary(matchId, cycle, capped);
                    return;
                }
            } catch (Exception ignored) {
                // Keep trying fallback model or deterministic summary.
            }
        }

        matchRepository.updateInningsSummary(matchId, cycle, fallback);
    }

    public String buildDeterministicInningsSummary(
            Match match,
            int inningsNumber,
            List<Ball> innBalls) {

        int totalRuns = 0;
        int wickets = 0;
        int legalBalls = 0;
        int fours = 0;
        int sixes = 0;
        Map<String, Integer> batterRuns = new LinkedHashMap<>();
        Map<String, Integer> bowlerWickets = new LinkedHashMap<>();

        for (Ball b : innBalls) {
            int runs = value(b.getRuns());
            int extras = value(b.getExtras());
            totalRuns += runs + extras;
            if (b.isLegalDelivery()) legalBalls++;
            if (runs == 4) fours++;
            if (runs == 6) sixes++;
            if (b.getBatter() != null) {
                batterRuns.merge(b.getBatter(), runs, Integer::sum);
            }
            if (b.isWicket()) {
                wickets++;
                if (b.getBowler() != null) {
                    bowlerWickets.merge(b.getBowler(), 1, Integer::sum);
                }
            }
        }

        String battingTeam = inningsNumber == 2 ? match.getTeamB() : match.getTeamA();
        String overs = (legalBalls / 6) + "." + (legalBalls % 6);
        String topBatter = batterRuns.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(e -> e.getKey() + " (" + e.getValue() + " runs)")
                .orElse("N/A");
        String topBowler = bowlerWickets.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(e -> e.getKey() + " (" + e.getValue() + " wkts)")
                .orElse("No wickets");

        return String.format(
                Locale.ROOT,
                "Innings %d Highlights (%s):\n• Total: %d/%d in %s overs (%d fours, %d sixes).\n• Top scorer: %s.\n• Leading bowler: %s.",
                inningsNumber, battingTeam, totalRuns, wickets, overs, fours, sixes, topBatter, topBowler
        );
    }

    private String callGroqModel(
            String model,
            String prompt,
            int maxTokens,
            double temperature,
            String apiKey) throws Exception {

        String requestBody = """
                {
                  "model": "%s",
                  "messages": [
                    {
                      "role": "user",
                      "content": %s
                    }
                  ],
                  "temperature": %.1f,
                  "max_completion_tokens": %d,
                  "reasoning_effort": "low"
                }
                """.formatted(
                model,
                objectMapper.writeValueAsString(prompt),
                temperature,
                maxTokens
        );

        String responseBody = restClient.post()
                .uri("")
                .header(
                        HttpHeaders.AUTHORIZATION,
                        "Bearer " + apiKey
                )
                .contentType(MediaType.APPLICATION_JSON)
                .body(requestBody)
                .retrieve()
                .body(String.class);

        JsonNode response = objectMapper.readTree(responseBody);

        return response
                .path("choices")
                .path(0)
                .path("message")
                .path("content")
                .asText("")
                .trim();
    }

    private String resolveApiKey() {
        if (configuredApiKey != null && !configuredApiKey.isBlank()) {
            return configuredApiKey;
        }
        return System.getenv("GROQ_API_KEY");
    }

    private int value(Integer number) {
        return number == null ? 0 : number;
    }
}
