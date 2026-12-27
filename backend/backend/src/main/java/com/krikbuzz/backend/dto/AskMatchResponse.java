
package com.krikbuzz.backend.dto;

public record AskMatchResponse(
        String matchSlug,
        String question,
        String answer
) {
}
