package com.krikbuzz.backend.dto;

public class OverPredictionResponse {

    private Long id;
    private String username;
    private Integer innings;
    private Integer over;
    private String bucket;
    private int points;
    private boolean scored;

    public OverPredictionResponse(
            Long id, String username, Integer innings,
            Integer over, String bucket, int points, boolean scored) {
        this.id = id;
        this.username = username;
        this.innings = innings;
        this.over = over;
        this.bucket = bucket;
        this.points = points;
        this.scored = scored;
    }

    public Long getId() { return id; }
    public String getUsername() { return username; }
    public Integer getInnings() { return innings; }
    public Integer getOver() { return over; }
    public String getBucket() { return bucket; }
    public int getPoints() { return points; }
    public boolean isScored() { return scored; }
}
