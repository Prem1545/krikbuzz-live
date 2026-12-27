package com.krikbuzz.backend.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.krikbuzz.backend.entity.User;
import com.krikbuzz.backend.entity.UserToken;
import com.krikbuzz.backend.repository.UserRepository;
import com.krikbuzz.backend.repository.UserTokenRepository;

@Component
public class AuthTokenFilter extends OncePerRequestFilter {

    private final UserRepository userRepository;
    private final UserTokenRepository userTokenRepository;

    public AuthTokenFilter(
            UserRepository userRepository,
            UserTokenRepository userTokenRepository) {
        this.userRepository = userRepository;
        this.userTokenRepository = userTokenRepository;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String authorization = request.getHeader("Authorization");

        if (authorization == null || authorization.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }

        if (authorization.length() < 7
                || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            reject(response, "Authorization header must use Bearer token");
            return;
        }

        String token = authorization.substring(7).trim();

        if (token.isEmpty()) {
            reject(response, "Invalid or expired Bearer token");
            return;
        }

        try {
            String tokenHash = hashToken(token);
            User user = resolveUserByTokenHash(tokenHash);

            if (user == null) {
                reject(response, "Invalid or expired Bearer token");
                return;
            }

            String role = user.getRole() == null || user.getRole().isBlank()
                    ? "FAN"
                    : user.getRole().trim().toUpperCase();

            if (!role.equals("FAN") && !role.equals("ADMIN")) {
                reject(response, "Invalid user role");
                return;
            }

            AuthenticatedUser principal = new AuthenticatedUser(
                    user.getId(),
                    user.getUsername(),
                    user.getEmail(),
                    role
            );

            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(
                            principal,
                            null,
                            List.of(new SimpleGrantedAuthority("ROLE_" + role))
                    );

            SecurityContextHolder.getContext().setAuthentication(authentication);
            filterChain.doFilter(request, response);

        } catch (Exception exception) {
            reject(response, "Invalid or expired Bearer token");
        }
    }

    private User resolveUserByTokenHash(String tokenHash) {
        UserToken userToken = userTokenRepository.findByTokenHashWithUser(tokenHash)
                .orElse(null);

        if (userToken != null) {
            if (userToken.getExpiresAt() != null
                    && userToken.getExpiresAt().isBefore(LocalDateTime.now())) {
                return null;
            }
            return userToken.getUser();
        }

        return userRepository.findByAuthTokenHash(tokenHash).orElse(null);
    }

    private String hashToken(String token) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(token.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash);
    }

    private void reject(HttpServletResponse response, String message)
            throws IOException {
        SecurityContextHolder.clearContext();
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.getWriter().write(
                "{\"error\":\"" + message + "\",\"message\":\"" + message + "\"}"
        );
    }
}
