
package com.krikbuzz.backend.config;

import java.util.List;

import jakarta.servlet.DispatcherType;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.krikbuzz.backend.security.AuthTokenFilter;

@Configuration
public class SecurityConfig {

    private final AuthTokenFilter authTokenFilter;

    public SecurityConfig(AuthTokenFilter authTokenFilter) {
        this.authTokenFilter = authTokenFilter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {

        http.cors(cors -> {})
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session ->
                session.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
            )
            .authorizeHttpRequests(auth -> auth

                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()

                // Allow browser CORS preflight requests
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()

                .requestMatchers(
                    "/api/health",
                    "/api/auth/**",
                    "/api/guests/**",
                    "/error"
                ).permitAll()

                .requestMatchers(HttpMethod.GET, "/api/matches/**").permitAll()

                .requestMatchers(HttpMethod.POST, "/api/matches/*/simulate")
                    .hasRole("ADMIN")

                .requestMatchers(HttpMethod.POST, "/api/matches")
                    .hasRole("ADMIN")

                .requestMatchers(HttpMethod.DELETE, "/api/matches/**")
                    .hasRole("ADMIN")

                .requestMatchers(
                    "/api/predictions/**",
                    "/api/leaderboard",
                    "/api/chat/**",
                    "/api/ask/**",
                    "/api/matches/*/predictions",
                    "/api/matches/*/leaderboard",
                    "/api/matches/*/chat",
                    "/api/matches/*/ask"
                ).permitAll()

                .requestMatchers(
                    "/ws",
                    "/ws/**",
                    "/stomp",
                    "/stomp/**"
                ).permitAll()

                .anyRequest().authenticated()
            );

        http.addFilterBefore(
            authTokenFilter,
            UsernamePasswordAuthenticationFilter.class
        );

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {

        CorsConfiguration configuration = new CorsConfiguration();

        configuration.setAllowedOrigins(List.of(
            "http://localhost:5173",
            "http://localhost:4173",
            "https://krikbuzz-live-three-ashen-12.vercel.app"
        ));

        configuration.setAllowedMethods(List.of(
            "GET", "POST", "PUT", "DELETE", "OPTIONS"
        ));

        configuration.setAllowedHeaders(List.of("*"));
        configuration.setAllowCredentials(true);
        configuration.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source =
            new UrlBasedCorsConfigurationSource();

        source.registerCorsConfiguration("/**", configuration);

        return source;
    }
}
