package com.dealership.scoring;

import com.dealership.preference.Criterion;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Turns importance ratings (0-10) into weights that sum to 1.0.
 * <p>
 * Method (normalization): weight(c) = rating(c) / sum of ratings of the applicable criteria.
 * Only relative importance matters: rating everything 10 equals rating everything 5.
 * A rating of 0 removes a criterion from the score.
 * <p>
 * <b>Applicable criteria:</b> a criterion that can't tell cars apart for this user (e.g. drivetrain
 * when the user has no drivetrain preference) is not applicable. It gets weight 0 and the remaining
 * weights are scaled up to sum to 1, so it neither inflates nor deflates the match percentage.
 * <p>
 * Criteria the user did not rate use {@link #DEFAULT_IMPORTANCE}. Those defaults are the
 * original fixed weights x 40, so a user who rates nothing gets the original weighting.
 * An explicit rating of 0 is never replaced by a default. If every applicable rating is 0 there is nothing to
 * divide by; {@code UserPreferences.build()} rejects such preferences, and this class refuses them too.
 * <p>
 * Weights depend only on the user, never on a car: a car missing a human-reviewed score keeps the same weights
 * as every other car (see {@code CriterionScore.Assessment}).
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

    /** Weights for a user's ratings with every criterion applicable. */
    public static ScoringWeights from(Map<Criterion, Integer> userImportance) {
        return from(userImportance, EnumSet.allOf(Criterion.class));
    }

    /**
     * Weights for a user's ratings over the applicable criteria only; the rest get weight 0.
     * Unrated criteria fall back to the defaults; explicit ratings (including 0) are kept.
     *
     * @throws IllegalArgumentException if every applicable criterion is rated 0
     */
    public static ScoringWeights from(Map<Criterion, Integer> userImportance, Set<Criterion> applicable) {
        Map<Criterion, Integer> ratings = new EnumMap<>(DEFAULT_IMPORTANCE);
        ratings.putAll(userImportance);

        int total = sumOver(ratings, applicable);
        if (total == 0) {
            throw new IllegalArgumentException(
                    "Every applicable criterion is rated 0, so nothing can be weighted: " + applicable);
        }

        Map<Criterion, Double> weights = new EnumMap<>(Criterion.class);
        for (Criterion criterion : Criterion.values()) {
            boolean counts = applicable.contains(criterion);
            weights.put(criterion, counts ? ratings.get(criterion) / (double) total : 0.0);
        }
        return new ScoringWeights(weights);
    }

    private static int sumOver(Map<Criterion, Integer> ratings, Set<Criterion> applicable) {
        int sum = 0;
        for (Criterion criterion : applicable) {
            sum += ratings.get(criterion);
        }
        return sum;
    }

    /** The default weighting (no user ratings). */
    public static ScoringWeights defaults() {
        return from(Map.of());
    }

    public double get(Criterion criterion) {
        return weights.get(criterion);
    }
}
