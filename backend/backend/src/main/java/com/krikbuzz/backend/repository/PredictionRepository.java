package com.krikbuzz.backend.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.krikbuzz.backend.entity.Prediction;

public interface PredictionRepository
        extends JpaRepository<Prediction, Long> {

    Optional<Prediction> findByMatch_IdAndUser_Id(
            Long matchId,
            Long userId
    );

    List<Prediction> findByMatch_Id(Long matchId);

    List<Prediction> findAllByOrderByPointsDesc();

    void deleteByMatch_Id(Long matchId);
}