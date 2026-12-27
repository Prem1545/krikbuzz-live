package com.krikbuzz.backend.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.krikbuzz.backend.dto.ChatMessageResponse;
import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.entity.User;
import com.krikbuzz.backend.service.ChatService;
import com.krikbuzz.backend.service.CurrentUserService;
import com.krikbuzz.backend.service.MatchService;

@RestController
public class ChatController {

    private final ChatService chatService;
    private final MatchService matchService;
    private final CurrentUserService currentUserService;

    public ChatController(
            ChatService chatService,
            MatchService matchService,
            CurrentUserService currentUserService) {
        this.chatService = chatService;
        this.matchService = matchService;
        this.currentUserService = currentUserService;
    }

    @GetMapping({
            "/api/chat/match/{matchId}",
            "/api/matches/{matchId}/chat"
    })
    public List<ChatMessageResponse> getMessages(
            @PathVariable String matchId) {

        Match match = matchService.resolveMatch(matchId);
        return chatService.getMessages(match.getId());
    }

    @PostMapping({
            "/api/chat/match/{matchId}",
            "/api/matches/{matchId}/chat"
    })
    @ResponseStatus(HttpStatus.CREATED)
    public ChatMessageResponse sendMessage(
            @PathVariable String matchId,
            @RequestBody(required = false) ChatRequest request) {

        User user = currentUserService.requireCurrentUser();
        Match match = matchService.resolveMatch(matchId);
        String message = request == null ? null : request.getMessage();

        if (message == null || message.isBlank()) {
            message = request == null ? null : request.getText();
        }

        return chatService.sendMessage(
                match.getId(),
                message,
                user
        );
    }

    public static class ChatRequest {

        private String message;
        private String text;

        public ChatRequest() {
        }

        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }

        public String getText() {
            return text;
        }

        public void setText(String text) {
            this.text = text;
        }
    }
}