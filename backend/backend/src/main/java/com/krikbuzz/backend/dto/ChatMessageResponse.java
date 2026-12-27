
package com.krikbuzz.backend.dto;

import java.time.LocalDateTime;

public class ChatMessageResponse {

    private Long id;
    private String username;
    private String message;
    private LocalDateTime createdAt;

    public ChatMessageResponse() {
    }

    public ChatMessageResponse(
            Long id,
            String username,
            String message,
            LocalDateTime createdAt) {

        this.id = id;
        this.username = username;
        this.message = message;
        this.createdAt = createdAt;
    }

    public Long getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getMessage() {
        return message;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
}
