
package com.krikbuzz.backend.entity;

import java.time.LocalDateTime;

import jakarta.persistence.*;

@Entity
@Table(name = "matches")
public class Match {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true)
    private String slug;

    private String teamA;
    private String teamB;
    private String venue;
    private String status;
    private String matchType;

    @Column(nullable = false)
    private boolean scoringCompleted = false;

    @Column
    private LocalDateTime completedAt;

    @Column
    private Integer currentCycle = 1;

    @Column
    private Long lastEventSequence;

    @Column(length = 1200)
    private String inningsSummary;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getSlug() {
        return slug;
    }

    public void setSlug(String slug) {
        this.slug = slug;
    }

    public String getTeamA() {
        return teamA;
    }

    public void setTeamA(String teamA) {
        this.teamA = teamA;
    }

    public String getTeamB() {
        return teamB;
    }

    public void setTeamB(String teamB) {
        this.teamB = teamB;
    }

    public String getVenue() {
        return venue;
    }

    public void setVenue(String venue) {
        this.venue = venue;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getMatchType() {
        return matchType;
    }

    public void setMatchType(String matchType) {
        this.matchType = matchType;
    }

    public boolean isScoringCompleted() {
        return scoringCompleted;
    }

    public void setScoringCompleted(boolean scoringCompleted) {
        this.scoringCompleted = scoringCompleted;
    }

    public LocalDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(LocalDateTime completedAt) {
        this.completedAt = completedAt;
    }

    public Integer getCurrentCycle() {
        return currentCycle;
    }

    public void setCurrentCycle(Integer currentCycle) {
        this.currentCycle = currentCycle;
    }

    public int effectiveCycle() {
        return currentCycle == null || currentCycle < 1 ? 1 : currentCycle;
    }

    public Long getLastEventSequence() {
        return lastEventSequence;
    }

    public void setLastEventSequence(Long lastEventSequence) {
        this.lastEventSequence = lastEventSequence;
    }

    public String getInningsSummary() {
        return inningsSummary;
    }

    public void setInningsSummary(String inningsSummary) {
        this.inningsSummary = inningsSummary;
    }
}
