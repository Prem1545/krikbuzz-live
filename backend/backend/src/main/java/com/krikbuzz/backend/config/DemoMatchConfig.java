package com.krikbuzz.backend.config;

import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.entity.User;
import com.krikbuzz.backend.repository.MatchRepository;
import com.krikbuzz.backend.repository.UserRepository;

@Configuration
public class DemoMatchConfig {

    @Bean
    CommandLineRunner createDemoMatch(
            MatchRepository matchRepository,
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            @Value("${app.admin.email:${ADMIN_EMAIL:}}") String adminEmail,
            @Value("${app.admin.password:${ADMIN_PASSWORD:}}") String adminPassword,
            @Value("${app.admin.name:${ADMIN_NAME:Krikbuzz Admin}}") String adminName) {

        return args -> {

            if (matchRepository.findBySlug("demo").isEmpty()) {

                Match match = new Match();

                match.setSlug("demo");
                match.setTeamA("India");
                match.setTeamB("Australia");
                match.setVenue("Rajiv Gandhi International Stadium, Hyderabad");
                match.setStatus("LIVE");
                match.setMatchType("T20");

                matchRepository.save(match);

                System.out.println("Krikbuzz Live demo match created!");
            }

            if (adminEmail != null && !adminEmail.isBlank()
                    && adminPassword != null && !adminPassword.isBlank()) {

                String normalizedEmail = adminEmail.trim().toLowerCase();
                User admin = userRepository.findByEmail(normalizedEmail).orElse(null);

                if (admin == null) {
                    admin = new User();
                    admin.setEmail(normalizedEmail);
                    admin.setUsername(
                            userRepository.findByUsername(adminName).isEmpty()
                                    ? adminName
                                    : "admin_" + UUID.randomUUID().toString().substring(0, 6));
                    admin.setGuestToken(UUID.randomUUID().toString());
                    admin.setPasswordHash(passwordEncoder.encode(adminPassword));
                    admin.setRole("ADMIN");
                    userRepository.save(admin);
                } else if (!"ADMIN".equalsIgnoreCase(admin.getRole())) {
                    admin.setRole("ADMIN");
                    userRepository.save(admin);
                }
            }
        };
    }
}
