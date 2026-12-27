package com.krikbuzz.backend.service;

import java.util.List;

import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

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
    private final GuestIdentityService guestIdentityService;
    private final SimpMessagingTemplate messagingTemplate;
    private final ChatRateLimitService chatRateLimitService;
    private final ChatModerationService chatModerationService;

    public ChatService(
            ChatMessageRepository chatMessageRepository,
            MatchRepository matchRepository,
            GuestIdentityService guestIdentityService,
            SimpMessagingTemplate messagingTemplate,
            ChatRateLimitService chatRateLimitService,
            ChatModerationService chatModerationService) {

        this.chatMessageRepository = chatMessageRepository;
        this.matchRepository = matchRepository;
        this.guestIdentityService = guestIdentityService;
        this.messagingTemplate = messagingTemplate;
        this.chatRateLimitService = chatRateLimitService;
        this.chatModerationService = chatModerationService;
    }

    @Transactional
    public ChatMessageResponse sendMessage(
            Long matchId,
            String message,
            String guestToken) {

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

        User user = guestIdentityService.getGuestByToken(guestToken);

        Match match = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Match not found."
                ));

        // Limit each guest to five messages in a rolling ten-second window.
        chatRateLimitService.checkLimit(user.getId());

        // Moderate before saving or broadcasting the message.
        chatModerationService.checkMessage(cleanMessage);

        ChatMessage chatMessage = new ChatMessage();
        chatMessage.setUser(user);
        chatMessage.setMatch(match);
        chatMessage.setMessage(cleanMessage);

        ChatMessage savedMessage =
                chatMessageRepository.save(chatMessage);

        ChatMessageResponse response = new ChatMessageResponse(
                savedMessage.getId(),
                user.getUsername(),
                savedMessage.getMessage(),
                savedMessage.getCreatedAt()
        );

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

        return chatMessageRepository
                .findTop100ByMatch_IdOrderByCreatedAtAsc(matchId)
                .stream()
                .map(chat -> new ChatMessageResponse(
                        chat.getId(),
                        chat.getUser().getUsername(),
                        chat.getMessage(),
                        chat.getCreatedAt()
                ))
                .toList();
    }
}