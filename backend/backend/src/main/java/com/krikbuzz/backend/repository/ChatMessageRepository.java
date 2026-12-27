package com.krikbuzz.backend.repository;

import java.util.List;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import com.krikbuzz.backend.entity.ChatMessage;

public interface ChatMessageRepository
        extends JpaRepository<ChatMessage, Long> {

    @EntityGraph(attributePaths = "user")
    List<ChatMessage> findTop100ByMatch_IdOrderByIdDesc(Long matchId);
}
