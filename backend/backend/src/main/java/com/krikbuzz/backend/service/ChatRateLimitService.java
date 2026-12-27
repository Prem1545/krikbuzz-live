package com.krikbuzz.backend.service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ChatRateLimitService {

    private static final int MAX_MESSAGES = 5;
    private static final long WINDOW_MILLIS = 10_000;

    private final ConcurrentHashMap<Long, Deque<Long>> userMessages =
            new ConcurrentHashMap<>();

    public void checkLimit(Long userId) {

        long now = System.currentTimeMillis();
        AtomicBoolean allowed = new AtomicBoolean(true);

        userMessages.compute(userId, (id, timestamps) -> {

            if (timestamps == null) {
                timestamps = new ArrayDeque<>();
            }

            while (!timestamps.isEmpty()
                    && now - timestamps.peekFirst() >= WINDOW_MILLIS) {
                timestamps.pollFirst();
            }

            if (timestamps.size() >= MAX_MESSAGES) {
                allowed.set(false);
                return timestamps;
            }

            timestamps.addLast(now);
            return timestamps;
        });

        if (userMessages.size() > 1000) {
            userMessages.entrySet().removeIf(entry -> {
                Deque<Long> q = entry.getValue();
                synchronized (q) {
                    return q.isEmpty() || (now - q.peekLast() >= WINDOW_MILLIS);
                }
            });
        }

        if (!allowed.get()) {
            throw new ResponseStatusException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "You can send only 5 chat messages every 10 seconds."
            );
        }
    }
}
