package com.krikbuzz.backend.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import com.krikbuzz.backend.entity.Match;

public interface MatchRepository extends JpaRepository<Match, Long> {

    Optional<Match> findBySlug(String slug);

    Optional<Match> findBySlugIgnoreCase(String slug);

    @Modifying
    @Transactional
    @Query("UPDATE Match m SET m.inningsSummary = :summary WHERE m.id = :id AND (m.currentCycle = :cycle OR (:cycle = 1 AND m.currentCycle IS NULL))")
    int updateInningsSummary(
            @Param("id") Long id,
            @Param("cycle") int cycle,
            @Param("summary") String summary
    );
}
