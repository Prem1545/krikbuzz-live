package com.krikbuzz.backend.dto;

public record AuthUserResponse(
        Long id,
        String name,
        String username,
        String email,
        String role
) {
}
