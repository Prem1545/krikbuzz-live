
package com.krikbuzz.backend.service;

import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.repository.BallRepository;

@Service
public class GeminiCommentaryService {

    private static final Logger logger =
            LoggerFactory.getLogger(GeminiCommentaryService.class);

    private static final String GROQ_URL =
            "https://api.groq.com/openai/v1/chat/completions";

    private static final String MODEL =
            "openai/gpt-oss-20b";

    private static final boolean ENABLE_AI_COMMENTARY =
            !"false".equalsIgnoreCase(
                    System.getenv("ENABLE_AI_COMMENTARY")
            );

    private final BallRepository ballRepository;
    private final LiveMatchBroadcaster broadcaster;
    private final RestClient restClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public GeminiCommentaryService(
            BallRepository ballRepository,
            LiveMatchBroadcaster broadcaster) {

        this.ballRepository = ballRepository;
        this.broadcaster = broadcaster;

        this.restClient = RestClient.builder()
                .baseUrl(GROQ_URL)
                .build();
    }

    @Async("taskExecutor")
    public void generateCommentary(Long ballId) {

        logger.info(
                "AI commentary method invoked for ball ID {}",
                ballId
        );

        if (!ENABLE_AI_COMMENTARY) {
            logger.warn("AI commentary is disabled.");
            return;
        }

        try {
            String apiKey = System.getenv("GROQ_API_KEY");

            if (apiKey == null || apiKey.isBlank()) {
                logger.error(
                        "GROQ_API_KEY environment variable is missing."
                );
                return;
            }

            Optional<Ball> optionalBall =
                    ballRepository.findByIdWithMatch(ballId);

            if (optionalBall.isEmpty()) {
                logger.warn("Ball {} no longer exists.", ballId);
                return;
            }

            Ball ball = optionalBall.get();

            String prompt = """
                    Act as a professional T20 cricket commentator.
                    Write exactly ONE short, exciting commentary sentence.
                    Maximum 25 words.
                    Use only the supplied facts. Do not invent details.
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

            String requestBody = """
                    {
                      "model": "%s",
                      "messages": [
                        {
                          "role": "user",
                          "content": %s
                        }
                      ],
                      "temperature": 0.7,
                      "max_completion_tokens": 300,
                      "reasoning_effort": "low"
                    }
                    """.formatted(
                    MODEL,
                    objectMapper.writeValueAsString(prompt)
            );

            logger.info(
                    "Sending Groq commentary request for ball {}",
                    ballId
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

            logger.info(
                    "Groq response received for ball {}",
                    ballId
            );

            JsonNode response =
                    objectMapper.readTree(responseBody);

            String commentary = response
                    .path("choices")
                    .path(0)
                    .path("message")
                    .path("content")
                    .asText("");

            if (commentary.isBlank()) {
                logger.warn(
                        "Groq returned empty commentary for ball {}",
                        ballId
                );
                return;
            }

            commentary = commentary.trim();

            if (commentary.length() > 500) {
                commentary = commentary.substring(0, 500);
            }

            int updatedRows = ballRepository.updateCommentary(
                    ballId,
                    commentary
            );

            if (updatedRows == 0) {
                logger.warn(
                        "Ball {} was removed before commentary update.",
                        ballId
                );
                return;
            }

            Optional<Ball> updatedBall =
                    ballRepository.findByIdWithMatch(ballId);

            if (updatedBall.isEmpty()) {
                return;
            }

            broadcaster.broadcast(
                    updatedBall.get().getMatch(),
                    updatedBall.get()
            );

            logger.info(
                    "Groq AI commentary generated and broadcast. Sequence: {}, commentary: {}",
                    eventSequence,
                    commentary
            );

        } catch (HttpClientErrorException.TooManyRequests exception) {

            logger.warn(
                    "Groq rate limit reached for ball {}. " +
                    "This ball will retain its fallback commentary. " +
                    "Future commentary requests will continue.",
                    ballId
            );

        } catch (Exception exception) {

            logger.error(
                    "Groq commentary generation failed for ball {}",
                    ballId,
                    exception
            );
        }
    }

    private int value(Integer number) {
        return number == null ? 0 : number;
    }
}
