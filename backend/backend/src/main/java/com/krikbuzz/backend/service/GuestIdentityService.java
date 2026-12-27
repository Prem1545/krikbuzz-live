package com.krikbuzz.backend.service;

import org.springframework.stereotype.Service;

import com.krikbuzz.backend.entity.User;
import com.krikbuzz.backend.repository.UserRepository;

@Service
public class GuestIdentityService {

    private final UserRepository userRepository;

    public GuestIdentityService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public User getGuestByToken(String token) {

        if (token == null || token.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Guest token is required");
        }

        return userRepository.findByGuestToken(token)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Invalid guest token"));
    }
}