package com.dealership.scoring;

import com.dealership.preference.Criterion;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * Turns importance ratings (0-10) into weights that sum to 1.0.
 * <p>
 * Method (normalization): weight(c) = rating(c) / sum of all ratings.
 * Only relative importance matters: rating everything 10 equals rating everything 5.
 * A rating of 0 removes a criterion from the score.
 * <p>
 * Criteria the user did not rate use {@link #DEFAULT_IMPORTANCE}. Those defaults are the
 * original fixed weights x 40, so a user who rates nothing gets the original weighting.
 * If every rating is 0 there is nothing to divide by, so the defaults are used instead.
 */
public final class ScoringWeights {

    /** Default ratings. Sum = 40, so default weights are 0.20 / 0.15 / 0.15 / 0.10 / 0.25 / 0.10 / 0.05. */
    public static final Map<Criterion, Integer> DEFAULT_IMPORTANCE;

    static {
        Map<Criterion, Integer> defaults = new EnumMap<>(Criterion.class);
        defaults.put(Criterion.BUDGET, 8);
        defaults.put(Criterion.FUEL_ECONOMY, 6);
        defaults.put(Criterion.PERFORMANCE, 6);
        defaults.put(Criterion.DRIVETRAIN_TRANSMISSION, 4);
        defaults.put(Criterion.USE_CASE, 10);
        defaults.put(Criterion.RELIABILITY, 4);
        defaults.put(Criterion.AFTERMARKET, 2);
        DEFAULT_IMPORTANCE = Collections.unmodifiableMap(defaults);
    }

    private final Map<Criterion, Double> weights;

    private ScoringWeights(Map<Criterion, Double> weights) {
        this.weights = Collections.unmodifiableMap(weights);
    }

    /** Weights for a user's ratings; unrated criteria fall back to the defaults. */
    public static ScoringWeights from(Map<Criterion, Integer> userImportance) {
        Map<Criterion, Integer> ratings = new EnumMap<>(DEFAULT_IMPORTANCE);
        ratings.putAll(userImportance);

        int total = ratings.values().stream().mapToInt(Integer::intValue).sum();
        if (total == 0) {
            ratings = new EnumMap<>(DEFAULT_IMPORTANCE);
            total = ratings.values().stream().mapToInt(Integer::intValue).sum();
        }

        Map<Criterion, Double> weights = new EnumMap<>(Criterion.class);
        for (Criterion criterion : Criterion.values()) {
            weights.put(criterion, ratings.get(criterion) / (double) total);
        }
        return new ScoringWeights(weights);
    }

    /** The default weighting (no user ratings). */
    public static ScoringWeights defaults() {
        return from(Map.of());
    }

    public double get(Criterion criterion) {
        return weights.get(criterion);
    }
}
