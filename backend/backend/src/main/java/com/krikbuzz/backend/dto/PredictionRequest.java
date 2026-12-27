
package com.krikbuzz.backend.dto;

public class PredictionRequest {

    private Long matchId;
    private String predictedWinner;

    public PredictionRequest() {
    }

    public Long getMatchId() {
        return matchId;
    }

    public void setMatchId(Long matchId) {
        this.matchId = matchId;
    }

    public String getPredictedWinner() {
        return predictedWinner;
    }

    public void setPredictedWinner(String predictedWinner) {
        this.predictedWinner = predictedWinner;
    }
}
