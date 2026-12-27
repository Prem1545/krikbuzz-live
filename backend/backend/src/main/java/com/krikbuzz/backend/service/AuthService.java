package com.krikbuzz.backend.service;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.krikbuzz.backend.dto.AuthResponse;
import com.krikbuzz.backend.dto.AuthUserResponse;
import com.krikbuzz.backend.dto.LoginRequest;
import com.krikbuzz.backend.dto.SignupRequest;
import com.krikbuzz.backend.entity.User;
import com.krikbuzz.backend.repository.UserRepository;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final BCryptPasswordEncoder passwordEncoder =
            new BCryptPasswordEncoder();

    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Transactional
    public AuthResponse signup(SignupRequest request) {

        if (request == null) {
            throw new IllegalArgumentException("Signup details are required");
        }

        String name = request.name() == null ? "" : request.name().trim();
        String email = request.email() == null
                ? ""
                : request.email().trim().toLowerCase();
        String password = request.password();

        if (name.length() < 3 || name.length() > 20) {
            throw new IllegalArgumentException(
                    "Name must contain between 3 and 20 characters");
        }

        if (!email.matches("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")) {
            throw new IllegalArgumentException("Enter a valid email address");
        }

        if (password == null || password.length() < 8) {
            throw new IllegalArgumentException(
                    "Password must contain at least 8 characters");
        }

        if (userRepository.findByUsername(name).isPresent()) {
            throw new IllegalArgumentException("Username is already taken");
        }

        if (userRepository.findByEmail(email).isPresent()) {
            throw new IllegalArgumentException("Email is already registered");
        }

        User user = new User();

        user.setUsername(name);
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(password));

        // Registered users also receive a guest token so existing
        // guest-based features continue to work.
        user.setGuestToken(UUID.randomUUID().toString());

        // Public signup must never allow users to choose their own role.
        user.setRole("FAN");

        String rawToken = generateToken();
        user.setAuthTokenHash(hashToken(rawToken));

        User savedUser = userRepository.save(user);

        AuthUserResponse userResponse = new AuthUserResponse(
                savedUser.getId(),
                savedUser.getUsername(),
                savedUser.getEmail(),
                savedUser.getRole()
        );

        return new AuthResponse(rawToken, userResponse);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {

        if (request == null
                || request.email() == null
                || request.password() == null) {
            throw new IllegalArgumentException(
                    "Email and password are required");
        }

        String email = request.email().trim().toLowerCase();

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Invalid email or password"));

        if (user.getPasswordHash() == null
                || !passwordEncoder.matches(
                        request.password(), user.getPasswordHash())) {
            throw new IllegalArgumentException(
                    "Invalid email or password");
        }

        String rawToken = generateToken();

        // Store only the token hash, never the raw Bearer token.
        user.setAuthTokenHash(hashToken(rawToken));
        userRepository.save(user);

        AuthUserResponse userResponse = new AuthUserResponse(
                user.getId(),
                user.getUsername(),
                user.getEmail(),
                user.getRole()
        );

        return new AuthResponse(rawToken, userResponse);
    }

    private String generateToken() {
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }

    private String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(
                    token.getBytes(java.nio.charset.StandardCharsets.UTF_8));

            return HexFormat.of().formatHex(hash);

        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Unable to generate authentication token", exception);
        }
    }
}