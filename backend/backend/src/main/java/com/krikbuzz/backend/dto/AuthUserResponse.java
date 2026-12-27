
package com.krikbuzz.backend.dto;

public record AuthUserResponse(
        Long id,
        String username,
        String email,
        String role
) {
}
