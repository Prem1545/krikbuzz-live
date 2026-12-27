package com.krikbuzz.backend.dto;

public class MatchScore {

    private int inningsNumber;
    private int totalRuns;
    private int wickets;
    private int legalBalls;
    private String overs;
    private double runRate;

    private int firstInningsRuns;
    private int firstInningsWickets;
    private int firstInningsLegalBalls;
    private String firstInningsOvers;
    private double firstInningsRunRate;

    private int target;
    private int runsRequired;
    private int ballsRemaining;
    private double requiredRunRate;

    private String matchStatus;
    private String matchResult;
    private String inningsSummary;

    public MatchScore(
            int inningsNumber,
            int totalRuns,
            int wickets,
            int legalBalls,
            int firstInningsRuns,
            int firstInningsWickets,
            int firstInningsLegalBalls) {
        this(inningsNumber, totalRuns, wickets, legalBalls,
                firstInningsRuns, firstInningsWickets, firstInningsLegalBalls,
                null, null, null);
    }

    public MatchScore(
            int inningsNumber,
            int totalRuns,
            int wickets,
            int legalBalls,
            int firstInningsRuns,
            int firstInningsWickets,
            int firstInningsLegalBalls,
            String matchStatus,
            String matchResult) {
        this(inningsNumber, totalRuns, wickets, legalBalls,
                firstInningsRuns, firstInningsWickets, firstInningsLegalBalls,
                matchStatus, matchResult, null);
    }

    public MatchScore(
            int inningsNumber,
            int totalRuns,
            int wickets,
            int legalBalls,
            int firstInningsRuns,
            int firstInningsWickets,
            int firstInningsLegalBalls,
            String matchStatus,
            String matchResult,
            String inningsSummary) {

        this.inningsNumber = inningsNumber;
        this.totalRuns = totalRuns;
        this.wickets = wickets;
        this.legalBalls = legalBalls;

        this.firstInningsRuns = firstInningsRuns;
        this.firstInningsWickets = firstInningsWickets;
        this.firstInningsLegalBalls = firstInningsLegalBalls;

        this.overs = calculateOvers(legalBalls);
        this.firstInningsOvers =
                calculateOvers(firstInningsLegalBalls);

        this.runRate = calculateRunRate(totalRuns, legalBalls);

        this.firstInningsRunRate =
                calculateRunRate(
                        firstInningsRuns,
                        firstInningsLegalBalls
                );

        if (inningsNumber == 2) {

            this.target = firstInningsRuns + 1;
            this.runsRequired = Math.max(0, target - totalRuns);
            this.ballsRemaining = Math.max(0, 120 - legalBalls);

            this.requiredRunRate = ballsRemaining > 0
                    ? calculateRunRate(runsRequired, ballsRemaining)
                    : 0.0;

        } else {

            this.target = 0;
            this.runsRequired = 0;
            this.ballsRemaining = 0;
            this.requiredRunRate = 0.0;
        }

        this.matchStatus = matchStatus;
        this.matchResult = matchResult;
        this.inningsSummary = inningsSummary;
    }

    private String calculateOvers(int legalBalls) {
        return (legalBalls / 6) + "." + (legalBalls % 6);
    }

    private double calculateRunRate(int runs, int legalBalls) {
        if (legalBalls == 0) {
            return 0.0;
        }

        return (double) runs * 6 / legalBalls;
    }

    public int getInningsNumber() {
        return inningsNumber;
    }

    public int getTotalRuns() {
        return totalRuns;
    }

    public int getWickets() {
        return wickets;
    }

    public int getLegalBalls() {
        return legalBalls;
    }

    public String getOvers() {
        return overs;
    }

    public double getRunRate() {
        return runRate;
    }

    public int getFirstInningsRuns() {
        return firstInningsRuns;
    }

    public int getFirstInningsWickets() {
        return firstInningsWickets;
    }

    public int getFirstInningsLegalBalls() {
        return firstInningsLegalBalls;
    }

    public String getFirstInningsOvers() {
        return firstInningsOvers;
    }

    public double getFirstInningsRunRate() {
        return firstInningsRunRate;
    }

    public int getTarget() {
        return target;
    }

    public int getRunsRequired() {
        return runsRequired;
    }

    public int getBallsRemaining() {
        return ballsRemaining;
    }

    public double getRequiredRunRate() {
        return requiredRunRate;
    }

    public String getMatchStatus() {
        return matchStatus;
    }

    public String getMatchResult() {
        return matchResult;
    }

    public String getInningsSummary() {
        return inningsSummary;
    }
}
