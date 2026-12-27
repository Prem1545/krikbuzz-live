package com.krikbuzz.backend.security;

public record AuthenticatedUser(
        Long id,
        String username,
        String email,
        String role
) {
}
