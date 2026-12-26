package com.dealership.scoring;

import com.dealership.preference.Criterion;

/**
 * How one criterion contributed to a car's match percentage.
 *
 * @param criterion what was scored
 * @param subScore  how well the car does on this criterion, 0-100
 * @param weight    how much the criterion counts for this user, 0-1 (all weights sum to 1)
 */
public record CriterionScore(Criterion criterion, double subScore, double weight) {

    /** Points this criterion adds to the match percentage: subScore x weight. */
    public double contribution() {
        return subScore * weight;
    }
}
