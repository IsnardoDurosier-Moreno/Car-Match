package com.dealership.scoring;

import com.dealership.preference.Criterion;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScoringWeightsTest {

    private static final double DELTA = 1e-9;

    /** Every criterion rated 0, then the given overrides applied. */
    private static Map<Criterion, Integer> onlyRated(Map<Criterion, Integer> ratings) {
        Map<Criterion, Integer> all = new EnumMap<>(Criterion.class);
        for (Criterion c : Criterion.values()) {
            all.put(c, 0);
        }
        all.putAll(ratings);
        return all;
    }

    @Test
    void defaultsMatchTheOriginalFixedWeights() {
        ScoringWeights weights = ScoringWeights.defaults();

        assertEquals(0.20, weights.get(Criterion.BUDGET), DELTA);
        assertEquals(0.15, weights.get(Criterion.FUEL_ECONOMY), DELTA);
        assertEquals(0.15, weights.get(Criterion.PERFORMANCE), DELTA);
        assertEquals(0.10, weights.get(Criterion.DRIVETRAIN_TRANSMISSION), DELTA);
        assertEquals(0.25, weights.get(Criterion.USE_CASE), DELTA);
        assertEquals(0.10, weights.get(Criterion.RELIABILITY), DELTA);
        assertEquals(0.05, weights.get(Criterion.AFTERMARKET), DELTA);
    }

    @Test
    void normalizesRatingsSoWeightsSumToOne() {
        // Spec example: performance 9, reliability 8, fuel 5, everything else 0. Total 22.
        ScoringWeights weights = ScoringWeights.from(onlyRated(Map.of(
                Criterion.PERFORMANCE, 9,
                Criterion.RELIABILITY, 8,
                Criterion.FUEL_ECONOMY, 5)));

        assertEquals(9 / 22.0, weights.get(Criterion.PERFORMANCE), DELTA);
        assertEquals(8 / 22.0, weights.get(Criterion.RELIABILITY), DELTA);
        assertEquals(5 / 22.0, weights.get(Criterion.FUEL_ECONOMY), DELTA);
        assertEquals(0.0, weights.get(Criterion.BUDGET), DELTA);

        double sum = 0;
        for (Criterion c : Criterion.values()) {
            sum += weights.get(c);
        }
        assertEquals(1.0, sum, DELTA);
    }

    @Test
    void onlyRelativeImportanceMatters() {
        ScoringWeights allTens = ScoringWeights.from(onlyRated(Map.of(
                Criterion.PERFORMANCE, 10, Criterion.RELIABILITY, 10)));
        ScoringWeights allFives = ScoringWeights.from(onlyRated(Map.of(
                Criterion.PERFORMANCE, 5, Criterion.RELIABILITY, 5)));

        assertEquals(allTens.get(Criterion.PERFORMANCE), allFives.get(Criterion.PERFORMANCE), DELTA);
        assertEquals(0.5, allTens.get(Criterion.PERFORMANCE), DELTA);
    }

    @Test
    void unratedCriteriaUseDefaultRatings() {
        // Only performance rated (10); the rest keep defaults. Total = 40 - 6 + 10 = 44.
        ScoringWeights weights = ScoringWeights.from(Map.of(Criterion.PERFORMANCE, 10));

        assertEquals(10 / 44.0, weights.get(Criterion.PERFORMANCE), DELTA);
        assertEquals(8 / 44.0, weights.get(Criterion.BUDGET), DELTA);
    }

    @Test
    void allZeroRatingsAreRefusedNotReplacedByDefaults() {
        // Used to fall back to the default ratings, overriding the user's explicit zeros.
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> ScoringWeights.from(onlyRated(Map.of())));
        assertTrue(e.getMessage().contains("rated 0"));
    }

    @Test
    void explicitZerosAreKeptWhileOneCriterionCounts() {
        ScoringWeights weights = ScoringWeights.from(onlyRated(Map.of(Criterion.RELIABILITY, 10)));

        assertEquals(1.0, weights.get(Criterion.RELIABILITY), DELTA);
        assertEquals(0.0, weights.get(Criterion.BUDGET), DELTA, "an explicit 0 never becomes the default 8");
    }

    @Test
    void notApplicableCriteriaGetZeroAndTheRestAreRescaled() {
        // Defaults without performance (6) and drivetrain (4): total 40 - 10 = 30.
        Set<Criterion> applicable = EnumSet.allOf(Criterion.class);
        applicable.remove(Criterion.PERFORMANCE);
        applicable.remove(Criterion.DRIVETRAIN_TRANSMISSION);

        ScoringWeights weights = ScoringWeights.from(Map.of(), applicable);

        assertEquals(0.0, weights.get(Criterion.PERFORMANCE), DELTA);
        assertEquals(0.0, weights.get(Criterion.DRIVETRAIN_TRANSMISSION), DELTA);
        assertEquals(8 / 30.0, weights.get(Criterion.BUDGET), DELTA);
        assertEquals(10 / 30.0, weights.get(Criterion.USE_CASE), DELTA);

        double sum = 0;
        for (Criterion c : Criterion.values()) {
            sum += weights.get(c);
        }
        assertEquals(1.0, sum, DELTA);
    }

    @Test
    void ratingsOnlyOnNotApplicableCriteriaAreRefusedNotReplacedByDefaults() {
        // The user cares only about drivetrain, which isn't applicable, and rated everything else 0.
        // This used to fall back to the defaults, overriding the explicit zeros (UserPreferences rejects it first).
        Set<Criterion> applicable = EnumSet.allOf(Criterion.class);
        applicable.remove(Criterion.DRIVETRAIN_TRANSMISSION);

        assertThrows(IllegalArgumentException.class, () -> ScoringWeights.from(
                onlyRated(Map.of(Criterion.DRIVETRAIN_TRANSMISSION, 10)), applicable));
    }
}
