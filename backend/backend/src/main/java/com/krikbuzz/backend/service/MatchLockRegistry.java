package com.krikbuzz.backend.service;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

import org.springframework.stereotype.Component;

@Component
public class MatchLockRegistry {

    private final ConcurrentHashMap<Long, ReentrantLock> locks =
            new ConcurrentHashMap<>();

    public ReentrantLock lockFor(Long matchId) {
        return locks.computeIfAbsent(matchId, id -> new ReentrantLock());
    }
}
