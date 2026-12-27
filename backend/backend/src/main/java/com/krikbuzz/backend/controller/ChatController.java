package com.krikbuzz.backend.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import com.krikbuzz.backend.dto.ChatMessageResponse;
import com.krikbuzz.backend.service.ChatService;

@RestController
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @GetMapping({
            "/api/chat/match/{matchId}",
            "/api/matches/{matchId}/chat"
    })
    public List<ChatMessageResponse> getMessages(
            @PathVariable Long matchId) {

        return chatService.getMessages(matchId);
    }

    @PostMapping({
            "/api/chat/match/{matchId}",
            "/api/matches/{matchId}/chat"
    })
    @ResponseStatus(HttpStatus.CREATED)
    public ChatMessageResponse sendMessage(
            @PathVariable Long matchId,
            @RequestBody ChatRequest request,
            @RequestHeader("X-Guest-Token") String guestToken) {

        String message = request.getMessage();

        if (message == null || message.isBlank()) {
            message = request.getText();
        }

        return chatService.sendMessage(
                matchId,
                message,
                guestToken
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