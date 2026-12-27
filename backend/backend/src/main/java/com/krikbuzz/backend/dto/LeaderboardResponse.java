package com.krikbuzz.backend.dto;

public class LeaderboardResponse {

    private int rank;
    private String username;
    private int totalPoints;

    public LeaderboardResponse(
            int rank,
            String username,
            int totalPoints) {

        this.rank = rank;
        this.username = username;
        this.totalPoints = totalPoints;
    }

    public int getRank() {
        return rank;
    }

    public String getUsername() {
        return username;
    }

    public int getTotalPoints() {
        return totalPoints;
    }
}