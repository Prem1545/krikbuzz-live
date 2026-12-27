
package com.krikbuzz.backend.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.krikbuzz.backend.entity.Match;
import com.krikbuzz.backend.repository.MatchRepository;

@Configuration
public class DemoMatchConfig {

    @Bean
    CommandLineRunner createDemoMatch(MatchRepository matchRepository) {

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
        };
    }
}
