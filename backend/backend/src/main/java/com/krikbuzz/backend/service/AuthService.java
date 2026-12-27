package com.krikbuzz.backend.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.krikbuzz.backend.dto.AuthResponse;
import com.krikbuzz.backend.dto.AuthUserResponse;
import com.krikbuzz.backend.dto.LoginRequest;
import com.krikbuzz.backend.dto.SignupRequest;
import com.krikbuzz.backend.entity.User;
import com.krikbuzz.backend.entity.UserToken;
import com.krikbuzz.backend.repository.UserRepository;
import com.krikbuzz.backend.repository.UserTokenRepository;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final UserTokenRepository userTokenRepository;
    private final PasswordEncoder passwordEncoder;

    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(
            UserRepository userRepository,
            UserTokenRepository userTokenRepository,
            PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.userTokenRepository = userTokenRepository;
        this.passwordEncoder = passwordEncoder;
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

        if (name.length() < 2 || name.length() > 50) {
            throw new IllegalArgumentException(
                    "Name must contain between 2 and 50 characters");
        }

        if (!email.matches("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")) {
            throw new IllegalArgumentException("Enter a valid email address");
        }

        if (password == null || password.length() < 8) {
            throw new IllegalArgumentException(
                    "Password must contain at least 8 characters");
        }

        if (userRepository.findByEmail(email).isPresent()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Email is already registered");
        }

        User user = new User();

        user.setUsername(resolveUniqueUsername(name));
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setGuestToken(UUID.randomUUID().toString());

        // Public signup must never allow users to choose their own role.
        user.setRole("FAN");

        String rawToken = generateToken();
        String tokenHash = hashToken(rawToken);
        user.setAuthTokenHash(tokenHash);

        User savedUser = userRepository.save(user);
        saveUserToken(savedUser, tokenHash);

        return new AuthResponse(rawToken, toUserResponse(savedUser));
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {

        if (request == null
                || request.email() == null
                || request.password() == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Email and password are required");
        }

        String email = request.email().trim().toLowerCase();

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Invalid email or password"));

        if (user.getPasswordHash() == null
                || !passwordEncoder.matches(
                        request.password(), user.getPasswordHash())) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Invalid email or password");
        }

        String rawToken = generateToken();
        String tokenHash = hashToken(rawToken);

        // Keep legacy column updated and persist multi-session token record.
        user.setAuthTokenHash(tokenHash);
        userRepository.save(user);
        saveUserToken(user, tokenHash);

        return new AuthResponse(rawToken, toUserResponse(user));
    }

    public AuthUserResponse toUserResponse(User user) {
        String role = user.getRole() == null || user.getRole().isBlank()
                ? "FAN"
                : user.getRole().toUpperCase();

        return new AuthUserResponse(
                user.getId(),
                user.getUsername(),
                user.getUsername(),
                user.getEmail(),
                role
        );
    }

    private String resolveUniqueUsername(String baseName) {
        String candidate = baseName.length() > 40
                ? baseName.substring(0, 40)
                : baseName;

        if (userRepository.findByUsername(candidate).isEmpty()) {
            return candidate;
        }

        for (int attempt = 0; attempt < 10; attempt++) {
            String suffix = "_" + UUID.randomUUID().toString().substring(0, 4);
            String withSuffix = (candidate.length() > 35
                    ? candidate.substring(0, 35)
                    : candidate) + suffix;
            if (userRepository.findByUsername(withSuffix).isEmpty()) {
                return withSuffix;
            }
        }

        return "fan_" + UUID.randomUUID().toString().substring(0, 8);
    }

    private void saveUserToken(User user, String tokenHash) {
        UserToken userToken = new UserToken();
        userToken.setUser(user);
        userToken.setTokenHash(tokenHash);
        userToken.setExpiresAt(LocalDateTime.now().plusDays(30));
        userTokenRepository.save(userToken);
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
            byte[] hash = digest.digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Unable to generate authentication token", exception);
        }
    }
}
