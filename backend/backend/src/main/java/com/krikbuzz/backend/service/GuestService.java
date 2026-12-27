
package com.krikbuzz.backend.service;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.krikbuzz.backend.dto.GuestRequest;
import com.krikbuzz.backend.dto.GuestResponse;
import com.krikbuzz.backend.entity.User;
import com.krikbuzz.backend.repository.UserRepository;

@Service
public class GuestService {

    private final UserRepository userRepository;

    public GuestService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional
    public GuestResponse createGuest(GuestRequest request) {

        if (request == null
                || request.getUsername() == null
                || request.getUsername().trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Username is required");
        }

        String username = request.getUsername().trim();

        if (username.length() < 3 || username.length() > 20) {
            throw new IllegalArgumentException(
                    "Username must be between 3 and 20 characters");
        }

        if (userRepository.findByUsername(username).isPresent()) {
            throw new IllegalArgumentException(
                    "This username is already taken");
        }

        User user = new User();
        user.setUsername(username);
        user.setGuestToken(UUID.randomUUID().toString());
        user.setRole("FAN");

        User savedUser = userRepository.save(user);

        return new GuestResponse(
                savedUser.getId(),
                savedUser.getUsername(),
                savedUser.getGuestToken()
        );
    }
}
