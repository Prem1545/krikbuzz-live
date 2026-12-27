package com.krikbuzz.backend.dto;

import com.fasterxml.jackson.annotation.JsonAlias;

public record SignupRequest(
    @JsonAlias("username") String name,
    String email,
    String password
) {}