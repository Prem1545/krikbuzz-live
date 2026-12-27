package com.krikbuzz.backend;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import com.krikbuzz.backend.repository.MatchRepository;
import com.krikbuzz.backend.repository.UserRepository;

@SpringBootTest
class BackendApplicationTests {

    @Autowired
    private MatchRepository matchRepository;

    @Autowired
    private UserRepository userRepository;

    @Test
    void contextLoadsAndSeedsDemoMatchAndAdmin() {
        assertThat(matchRepository.findBySlug("demo")).isPresent();
        assertThat(userRepository.findByEmail("admin@krikbuzz.test"))
                .isPresent()
                .get()
                .extracting("role")
                .isEqualTo("ADMIN");
    }
}
