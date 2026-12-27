
package com.krikbuzz.backend.dto;

public record AuthResponse(
        String token,
        AuthUserResponse user
) {
}
