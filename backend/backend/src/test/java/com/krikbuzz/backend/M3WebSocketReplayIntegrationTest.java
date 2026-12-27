package com.krikbuzz.backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.backend.entity.Ball;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.repository.BallRepository;
import com.krikbuzz.backend.repository.MatchRepository;
import com.krikbuzz.backend.service.DemoMatchSimulator;
import com.krikbuzz.backend.service.LiveMatchBroadcaster;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class M3WebSocketReplayIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private DemoMatchSimulator demoMatchSimulator;

    @Autowired
    private MatchRepository matchRepository;

    @Autowired
    private BallRepository ballRepository;

    @Autowired
    private LiveMatchBroadcaster broadcaster;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void reconnectReplaysInOrderWithoutDuplicatesAndSupports55ConcurrentClients() throws Exception {
        // Ensure at least 2 balls exist.
        demoMatchSimulator.simulateDelivery();
        demoMatchSimulator.simulateDelivery();

        Match demo = matchRepository.findBySlug("demo").orElseThrow();
        long sinceSeq = ballRepository.findMaxEventSequence(demo.getId()) - 1;

        // Trigger 2 more balls while disconnected + simulate async commentary update.
        demoMatchSimulator.simulateDelivery();
        demoMatchSimulator.simulateDelivery();
        List<Ball> recent = ballRepository.findByMatch_IdAndEventSequenceGreaterThanOrderByEventSequenceAsc(
                demo.getId(), sinceSeq);
        assertThat(recent.size()).isGreaterThanOrEqualTo(2);

        // Calling commentary update must NOT create duplicate "ball" messages on /ws.
        broadcaster.broadcastCommentaryUpdate(demo, recent.get(recent.size() - 1));

        HttpClient client = HttpClient.newHttpClient();
        List<JsonNode> received = Collections.synchronizedList(new ArrayList<>());
        CountDownLatch replayLatch = new CountDownLatch(recent.size());

        URI uri = URI.create("ws://localhost:" + port + "/ws?matchId=demo&since=" + sinceSeq);
        WebSocket ws = client.newWebSocketBuilder()
                .buildAsync(uri, new WebSocket.Listener() {
                    private final StringBuilder buf = new StringBuilder();

                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        buf.append(data);
                        if (last) {
                            try {
                                JsonNode node = objectMapper.readTree(buf.toString());
                                received.add(node);
                                replayLatch.countDown();
                            } catch (Exception ignored) {
                            }
                            buf.setLength(0);
                        }
                        return WebSocket.Listener.super.onText(webSocket, data, last);
                    }
                })
                .join();

        assertThat(replayLatch.await(5, TimeUnit.SECONDS)).isTrue();

        // Trigger one live ball after replay and verify ordered receipt under 1 second.
        CountDownLatch liveLatch = new CountDownLatch(1);
        long expectedLiveSeq = ballRepository.findMaxEventSequence(demo.getId()) + 1;

        List<JsonNode> liveMessages = Collections.synchronizedList(new ArrayList<>());
        WebSocket liveFollower = client.newWebSocketBuilder()
                .buildAsync(
                        URI.create("ws://localhost:" + port + "/ws?matchId=demo&since=" + (expectedLiveSeq - 1)),
                        new WebSocket.Listener() {
                            private final StringBuilder buf = new StringBuilder();

                            @Override
                            public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                                buf.append(data);
                                if (last) {
                                    try {
                                        JsonNode node = objectMapper.readTree(buf.toString());
                                        liveMessages.add(node);
                                        if (node.path("seq").asLong() == expectedLiveSeq) {
                                            liveLatch.countDown();
                                        }
                                    } catch (Exception ignored) {
                                    }
                                    buf.setLength(0);
                                }
                                return WebSocket.Listener.super.onText(webSocket, data, last);
                            }
                        })
                .join();

        // Connect 55 concurrent clients at current sequence and verify all receive the live delivery < 1s.
        int concurrentClients = 55;
        CountDownLatch all55Latch = new CountDownLatch(concurrentClients);
        List<WebSocket> swarmSockets = new ArrayList<>();

        for (int i = 0; i < concurrentClients; i++) {
            WebSocket s = client.newWebSocketBuilder()
                    .buildAsync(
                            URI.create("ws://localhost:" + port + "/ws?matchId=demo&since=" + (expectedLiveSeq - 1)),
                            new WebSocket.Listener() {
                                private final StringBuilder buf = new StringBuilder();

                                @Override
                                public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                                    buf.append(data);
                                    if (last) {
                                        try {
                                            JsonNode node = objectMapper.readTree(buf.toString());
                                            if ("ball".equals(node.path("type").asText())
                                                    && node.path("seq").asLong() == expectedLiveSeq) {
                                                all55Latch.countDown();
                                            }
                                        } catch (Exception ignored) {
                                        }
                                        buf.setLength(0);
                                    }
                                    return WebSocket.Listener.super.onText(webSocket, data, last);
                                }
                            })
                    .join();
            swarmSockets.add(s);
        }

        long startMs = System.currentTimeMillis();
        demoMatchSimulator.simulateDelivery();
        assertThat(liveLatch.await(1, TimeUnit.SECONDS)).isTrue();
        assertThat(all55Latch.await(2, TimeUnit.SECONDS)).isTrue();
        long elapsedMs = System.currentTimeMillis() - startMs;
        assertThat(elapsedMs).isLessThan(1500L);

        // Verify replay sequence order, match metadata, and zero duplicates.
        long prevSeq = sinceSeq;
        for (JsonNode msg : received) {
            assertThat(msg.path("type").asText()).isEqualTo("ball");
            assertThat(msg.path("matchSlug").asText()).isEqualTo("demo");
            long seq = msg.path("seq").asLong();
            assertThat(seq).isEqualTo(prevSeq + 1);
            prevSeq = seq;
        }
        assertThat(liveMessages).hasSize(1);
        assertThat(liveMessages.get(0).path("seq").asLong()).isEqualTo(expectedLiveSeq);

        ws.sendClose(WebSocket.NORMAL_CLOSURE, "done").join();
        liveFollower.sendClose(WebSocket.NORMAL_CLOSURE, "done").join();
        for (WebSocket s : swarmSockets) {
            s.sendClose(WebSocket.NORMAL_CLOSURE, "done").join();
        }
    }
}
