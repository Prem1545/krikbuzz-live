package com.krikbuzz.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.krikbuzz.backend.entity.FanMatchScore;

public interface FanMatchScoreRepository
        extends JpaRepository<FanMatchScore, Long> {

    Optional<FanMatchScore> findByMatch_IdAndUser_Id(Long matchId, Long userId);

    @Query("SELECT f FROM FanMatchScore f JOIN FETCH f.user WHERE f.match.id = :matchId ORDER BY f.points DESC, f.user.username ASC")
    List<FanMatchScore> findLeaderboardByMatchId(@Param("matchId") Long matchId);
}
