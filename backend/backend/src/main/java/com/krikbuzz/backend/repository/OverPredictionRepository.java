package com.krikbuzz.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.krikbuzz.backend.entity.OverPrediction;

public interface OverPredictionRepository
        extends JpaRepository<OverPrediction, Long> {

    Optional<OverPrediction> findByMatch_IdAndUser_IdAndInningsNumberAndOverNumber(
            Long matchId, Long userId, Integer inningsNumber, Integer overNumber);

    List<OverPrediction> findByMatch_Id(Long matchId);

    List<OverPrediction> findByMatch_IdAndInningsNumberAndOverNumber(
            Long matchId, Integer inningsNumber, Integer overNumber);

    void deleteByMatch_Id(Long matchId);
}
