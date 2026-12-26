package com.dealership.model;

import com.dealership.explanation.Explanation;
import com.dealership.scoring.ScoreBreakdown;

public class CarRecommendation {

    private final Car car;
    private final ScoreBreakdown breakdown;
    private final Explanation explanation;
    private final int rank;

    public CarRecommendation(Car car, ScoreBreakdown breakdown, Explanation explanation, int rank) {
        this.car = car;
        this.breakdown = breakdown;
        this.explanation = explanation;
        this.rank = rank;
    }

    public Car getCar() {
        return car;
    }

    /** Read from the breakdown, so the total and its details always agree. */
    public double getMatchPercentage() {
        return breakdown.total();
    }

    /** Per-criterion sub-scores, weights, and contributions behind the match percentage. */
    public ScoreBreakdown getBreakdown() {
        return breakdown;
    }

    /** Plain-language strengths and drawbacks for this user. */
    public Explanation getExplanation() {
        return explanation;
    }

    public int getRank() {
        return rank;
    }
}
