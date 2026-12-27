
package com.krikbuzz.backend.dto;

public class PredictionResponse {

    private Long id;
    private String username;
    private String predictedWinner;
    private int points;

    public PredictionResponse(
            Long id,
            String username,
            String predictedWinner,
            int points) {

        this.id = id;
        this.username = username;
        this.predictedWinner = predictedWinner;
        this.points = points;
    }

    public Long getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getPredictedWinner() {
        return predictedWinner;
    }

    public int getPoints() {
        return points;
    }
}
