package com.dealership.scoring;

import com.dealership.preference.Criterion;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Per-criterion detail behind a match percentage.
 * <p>
 * Holds one {@link CriterionScore} for each applicable criterion (see {@code UserPreferences.applicableCriteria}),
 * in {@link Criterion} declaration order. Criteria that can't tell cars apart for this user are absent; an
 * applicable criterion the user rated 0 is present with weight 0. A criterion the car has not been assessed on is
 * present too, with its full weight and no demonstrated points.
 * <p>
 * Three figures (SCORING.md):
 * <ul>
 *   <li>{@link #total()}: the <b>demonstrated match</b>, the points the evidence shows. Ranking uses it.</li>
 *   <li>{@link #potential()}: the <b>potential match</b>, the best case if every missing assessment turned out as
 *       favourable as possible. A possibility, not a prediction.</li>
 *   <li>{@link #coverage()}: the share of the user's weighted priorities that is assessed:
 *       100 - (potential - demonstrated).</li>
 * </ul>
 * Only those three are rounded. Sub-scores, weights, and contributions keep full precision so the contributions add
 * up to the demonstrated total.
 */
public final class ScoreBreakdown {

    private final Map<Criterion, CriterionScore> scores;

    public ScoreBreakdown(Map<Criterion, CriterionScore> scores) {
        this.scores = Collections.unmodifiableMap(new EnumMap<>(scores));
    }

    /** The applicable criteria's scores, in Criterion order. */
    public List<CriterionScore> criteria() {
        return List.copyOf(scores.values());
    }

    /** The score for one criterion, or empty if it wasn't applicable for this user. */
    public Optional<CriterionScore> get(Criterion criterion) {
        return Optional.ofNullable(scores.get(criterion));
    }

    /** Sum of demonstrated contributions, unrounded. */
    public double unroundedTotal() {
        double total = 0;
        for (CriterionScore score : scores.values()) {
            total += score.contribution();
        }
        return total;
    }

    /** Sum of potential contributions, unrounded. */
    public double unroundedPotential() {
        double total = 0;
        for (CriterionScore score : scores.values()) {
            total += score.potentialContribution();
        }
        return total;
    }

    /** The demonstrated match percentage, rounded to 1 decimal. Equals the match when everything is assessed. */
    public double total() {
        return round(unroundedTotal());
    }

    /** The potential (best-case) match percentage, rounded to 1 decimal. Equals {@link #total()} when complete. */
    public double potential() {
        return round(unroundedPotential());
    }

    /** Percentage of the user's weighted priorities that is assessed, rounded to 1 decimal. */
    public double coverage() {
        return round(100 - (unroundedPotential() - unroundedTotal()));
    }

    /** True when nothing the user gave weight to is missing an assessment (coverage is 100%). */
    public boolean isComplete() {
        return scores.values().stream().noneMatch(score -> score.weight() > 0 && !score.isAssessed());
    }

    private static double round(double value) {
        return BigDecimal.valueOf(value).setScale(1, RoundingMode.HALF_UP).doubleValue();
    }
}
