package com.krikbuzz.backend.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import com.krikbuzz.backend.dto.ChatMessageResponse;
import com.krikbuzz.backend.entity.ChatMessage;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.entity.User;
import com.krikbuzz.backend.repository.ChatMessageRepository;
import com.krikbuzz.backend.repository.MatchRepository;

@Service
public class ChatService {

    private final ChatMessageRepository chatMessageRepository;
    private final MatchRepository matchRepository;
    private final SimpMessagingTemplate messagingTemplate;
    private final ChatRateLimitService chatRateLimitService;
    private final ChatModerationService chatModerationService;
    private final TransactionTemplate transactionTemplate;

    public ChatService(
            ChatMessageRepository chatMessageRepository,
            MatchRepository matchRepository,
            SimpMessagingTemplate messagingTemplate,
            ChatRateLimitService chatRateLimitService,
            ChatModerationService chatModerationService,
            PlatformTransactionManager transactionManager) {

        this.chatMessageRepository = chatMessageRepository;
        this.matchRepository = matchRepository;
        this.messagingTemplate = messagingTemplate;
        this.chatRateLimitService = chatRateLimitService;
        this.chatModerationService = chatModerationService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public ChatMessageResponse sendMessage(
            Long matchId,
            String message,
            User user) {

        if (message == null || message.trim().isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Message cannot be empty."
            );
        }

        String cleanMessage = message.trim();

        if (cleanMessage.length() > 500) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Message cannot exceed 500 characters."
            );
        }

        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Match not found."
                ));

        // Enforce rate limit and AI moderation outside the DB transaction
        // so database connections are never held during Groq HTTP calls.
        chatRateLimitService.checkLimit(user.getId());
        chatModerationService.checkMessage(cleanMessage);

        ChatMessageResponse response = transactionTemplate.execute(status -> {
            ChatMessage chatMessage = new ChatMessage();
            chatMessage.setUser(user);
            chatMessage.setMatch(match);
            chatMessage.setMessage(cleanMessage);

            ChatMessage savedMessage =
                    chatMessageRepository.save(chatMessage);

            return new ChatMessageResponse(
                    savedMessage.getId(),
                    user.getUsername(),
                    savedMessage.getMessage(),
                    savedMessage.getCreatedAt()
            );
        });

        messagingTemplate.convertAndSend(
                "/topic/matches/" + match.getSlug() + "/chat",
                response
        );

        return response;
    }

    @Transactional(readOnly = true)
    public List<ChatMessageResponse> getMessages(Long matchId) {

        if (!matchRepository.existsById(matchId)) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Match not found."
            );
        }

        List<ChatMessage> latest = new ArrayList<>(
                chatMessageRepository.findTop100ByMatch_IdOrderByIdDesc(matchId)
        );
        Collections.reverse(latest);

        return latest.stream()
                .map(chat -> new ChatMessageResponse(
                        chat.getId(),
                        chat.getUser().getUsername(),
                        chat.getMessage(),
                        chat.getCreatedAt()
                ))
                .toList();
    }
}
