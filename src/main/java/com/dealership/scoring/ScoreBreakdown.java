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
 * Holds one {@link CriterionScore} for each applicable criterion (see
 * {@code RecommendationScorer.applicableCriteria}), in {@link Criterion} declaration order.
 * Criteria that can't tell cars apart for this user are absent; an applicable criterion the
 * user rated 0 is present with weight 0.
 * <p>
 * Only {@link #total()} is rounded. Sub-scores, weights, and contributions keep full precision
 * so the contributions add up to the total.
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

    /** Sum of contributions, unrounded. */
    public double unroundedTotal() {
        double total = 0;
        for (CriterionScore score : scores.values()) {
            total += score.contribution();
        }
        return total;
    }

    /** The match percentage: sum of contributions, rounded to 1 decimal. */
    public double total() {
        return BigDecimal.valueOf(unroundedTotal())
                .setScale(1, RoundingMode.HALF_UP)
                .doubleValue();
    }
}
