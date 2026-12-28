package com.dealership.scoring;

import com.dealership.preference.Criterion;

/**
 * How one criterion contributed to a car's match.
 * <p>
 * Most criteria are fully {@link Assessment#ASSESSED}: they have one sub-score. Reliability and aftermarket support
 * come from human-reviewed assessments (CURATION.md) and may not exist yet. Then there is no sub-score at all, only
 * the range it could fall in:
 * <ul>
 *   <li>{@code demonstratedSubScore}: what the evidence shows. A criterion that is {@link Assessment#NOT_ASSESSED}
 *       demonstrates nothing, so it adds no points to the demonstrated match. That is missing information, not a
 *       score of 0, and {@link #subScore()} refuses to return a number for it.</li>
 *   <li>{@code potentialSubScore}: the best it could turn out to be (100 when nothing is known).</li>
 * </ul>
 * For an assessed criterion both are equal to the sub-score.
 *
 * @param criterion            what was scored
 * @param weight               how much the criterion counts for this user, 0-1 (all weights sum to 1); the same for
 *                             every car, whether or not it is assessed
 * @param assessment           whether the sub-score is known
 * @param demonstratedSubScore the part of the sub-score the evidence demonstrates, 0-100
 * @param potentialSubScore    the best the sub-score could be once everything is assessed, 0-100
 */
public record CriterionScore(Criterion criterion, double weight, Assessment assessment,
                             double demonstratedSubScore, double potentialSubScore) {

    /** Whether a criterion's sub-score is known. */
    public enum Assessment {
        /** The sub-score is known. */
        ASSESSED,
        /** Part of the sub-score is known (a use case with an unassessed component). */
        PARTLY_ASSESSED,
        /** Nothing is known: no human-reviewed assessment exists yet. */
        NOT_ASSESSED
    }

    public CriterionScore {
        if (demonstratedSubScore > potentialSubScore) {
            throw new IllegalArgumentException("demonstrated sub-score above potential for " + criterion);
        }
        if (assessment == Assessment.ASSESSED && demonstratedSubScore != potentialSubScore) {
            throw new IllegalArgumentException("an assessed criterion has one sub-score: " + criterion);
        }
    }

    /** A criterion whose sub-score is known. */
    public CriterionScore(Criterion criterion, double subScore, double weight) {
        this(criterion, weight, Assessment.ASSESSED, subScore, subScore);
    }

    /** A criterion with no assessment: nothing demonstrated, up to 100 possible. */
    public static CriterionScore notAssessed(Criterion criterion, double weight) {
        return new CriterionScore(criterion, weight, Assessment.NOT_ASSESSED, 0, 100);
    }

    /** A criterion partly known: the evidence shows {@code demonstrated}, and it could be up to {@code potential}. */
    public static CriterionScore partlyAssessed(Criterion criterion, double weight,
                                                double demonstrated, double potential) {
        return new CriterionScore(criterion, weight, Assessment.PARTLY_ASSESSED, demonstrated, potential);
    }

    public boolean isAssessed() {
        return assessment == Assessment.ASSESSED;
    }

    /**
     * The sub-score, 0-100.
     *
     * @throws IllegalStateException if the criterion is not fully assessed: there is no sub-score to report, and
     *                               using a stand-in such as 0 would turn missing information into a poor score
     */
    public double subScore() {
        if (!isAssessed()) {
            throw new IllegalStateException(criterion + " is " + assessment + "; it has no sub-score");
        }
        return demonstratedSubScore;
    }

    /** Points the evidence demonstrates: demonstrated sub-score x weight (none for a criterion not assessed). */
    public double contribution() {
        return demonstratedSubScore * weight;
    }

    /** Readable form; a criterion that is not assessed is shown as such, never as a sub-score of 0. */
    @Override
    public String toString() {
        return switch (assessment) {
            case ASSESSED -> String.format("%s: %.1f x %.3f", criterion, demonstratedSubScore, weight);
            case PARTLY_ASSESSED -> String.format("%s: partly assessed, %.1f demonstrated, best case %.1f, x %.3f",
                    criterion, demonstratedSubScore, potentialSubScore, weight);
            case NOT_ASSESSED -> String.format("%s: not assessed, best case %.1f, x %.3f",
                    criterion, potentialSubScore, weight);
        };
    }

    /** The most points this criterion could add once it is fully assessed. */
    public double potentialContribution() {
        return potentialSubScore * weight;
    }
}
