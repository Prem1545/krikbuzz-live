package com.krikbuzz.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import com.krikbuzz.backend.entity.Ball;

public interface BallRepository extends JpaRepository<Ball, Long> {

    List<Ball> findByMatch_IdOrderByEventSequenceAsc(Long matchId);

    @Query("SELECT b FROM Ball b WHERE b.match.id = :matchId AND (b.matchCycle = :cycle OR (:cycle = 1 AND b.matchCycle IS NULL)) ORDER BY b.eventSequence ASC")
    List<Ball> findCycleBalls(@Param("matchId") Long matchId, @Param("cycle") int cycle);

    @Query("SELECT COALESCE(MAX(b.eventSequence), 0) FROM Ball b WHERE b.match.id = :matchId")
    Long findMaxEventSequence(@Param("matchId") Long matchId);

    List<Ball> findByMatch_IdAndEventSequenceGreaterThanOrderByEventSequenceAsc(
            Long matchId, Long eventSequence);

    List<Ball> findTop10ByMatch_IdOrderByEventSequenceDesc(Long matchId);

    @Query("SELECT b FROM Ball b JOIN FETCH b.match WHERE b.id = :id")
    Optional<Ball> findByIdWithMatch(@Param("id") Long id);

    @Modifying
    @Transactional
    @Query("UPDATE Ball b SET b.commentary = :commentary WHERE b.id = :id")
    int updateCommentary(
            @Param("id") Long id,
            @Param("commentary") String commentary
    );
}
