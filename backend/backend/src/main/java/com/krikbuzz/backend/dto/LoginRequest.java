
package com.krikbuzz.backend.dto;

public record LoginRequest(
        String email,
        String password
) {
}
