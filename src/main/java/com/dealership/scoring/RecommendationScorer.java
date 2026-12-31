package com.dealership.scoring;

import com.dealership.model.Car;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.usecase.UseCaseScorer;

import java.math.BigDecimal;
import java.time.Year;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

public class RecommendationScorer {

    private final UseCaseScorer useCaseScorer;
    private final int currentYear;

    /** Production use: real current year. */
    public RecommendationScorer() {
        this(Year.now().getValue());
    }

    /** Tests can fix the year so prices (new vs used) don't change over time. */
    public RecommendationScorer(int currentYear) {
        this.useCaseScorer = new UseCaseScorer();
        this.currentYear = currentYear;
    }

    /** The year used to decide new vs used pricing. */
    public int currentYear() {
        return currentYear;
    }

    /**
     * The demonstrated match: weighted sum of the per-criterion sub-scores (each 0-100). Weights come from the
     * user's importance ratings (see ScoringWeights), so the result is also 0-100.
     * Only applicable criteria are scored and weighted (see {@link #applicableCriteria}); a criterion the car has not
     * been assessed on keeps its weight and adds no demonstrated points (see {@link ScoreBreakdown}).
     */
    public double score(Car car, UserPreferences prefs) {
        return scoreWithBreakdown(car, prefs).total();
    }

    /**
     * The same calculation as {@link #score}, but keeps each applicable criterion's sub-score (or, when it is not
     * assessed, its demonstrated and potential range), weight, and contribution instead of only the total.
     * <p>
     * The weights depend only on the user, so every car is weighted the same way. A car missing a human-reviewed
     * score is not re-weighted around the gap: that would assume the missing score equals the car's other scores,
     * which could rank it above a car with a known, good score.
     */
    public ScoreBreakdown scoreWithBreakdown(Car car, UserPreferences prefs) {
        Set<Criterion> applicable = applicableCriteria(prefs);
        ScoringWeights weights = ScoringWeights.from(prefs.getImportance(), applicable);

        Map<Criterion, CriterionScore> scores = new EnumMap<>(Criterion.class);
        for (Criterion criterion : applicable) {
            scores.put(criterion, scoreCriterion(criterion, weights.get(criterion), car, prefs));
        }
        return new ScoreBreakdown(scores);
    }

    /** See {@link UserPreferences#applicableCriteria()}. */
    Set<Criterion> applicableCriteria(UserPreferences prefs) {
        return prefs.applicableCriteria();
    }

    private CriterionScore scoreCriterion(Criterion criterion, double weight, Car car, UserPreferences prefs) {
        return switch (criterion) {
            case BUDGET -> new CriterionScore(criterion, scoreBudgetFit(car, prefs), weight);
            // No verified gasoline MPG (unknown, or a BEV or PHEV under option A): not assessed, never a score of 0.
            case FUEL_ECONOMY -> car.getMpgAverage() == null
                    ? CriterionScore.notAssessed(criterion, weight)
                    : new CriterionScore(criterion, scoreFuelEconomy(car, prefs), weight);
            case PERFORMANCE -> new CriterionScore(criterion, scorePerformance(car, prefs), weight);
            case DRIVETRAIN_TRANSMISSION ->
                    new CriterionScore(criterion, scoreDrivetrainTransmission(car, prefs), weight);
            case USE_CASE -> scoreUseCase(car, prefs, weight);
            case RELIABILITY -> car.getReliabilityScore() == null
                    ? CriterionScore.notAssessed(criterion, weight)
                    : new CriterionScore(criterion, car.getReliabilityScore().doubleValue(), weight);
            case AFTERMARKET -> car.getAftermarketSupport() == null
                    ? CriterionScore.notAssessed(criterion, weight)
                    : new CriterionScore(criterion, scoreAftermarket(car, prefs), weight);
        };
    }

    private CriterionScore scoreUseCase(Car car, UserPreferences prefs, double weight) {
        UseCaseScorer.Bounds bounds = useCaseScorer.boundsForAllUseCases(
                car, prefs.getPrimaryUseCase(), prefs.getSecondaryUseCases());
        if (bounds.isComplete()) {
            return new CriterionScore(Criterion.USE_CASE, bounds.demonstrated(), weight);
        }
        return CriterionScore.partlyAssessed(Criterion.USE_CASE, weight, bounds.demonstrated(), bounds.potential());
    }

    /**
     * Budget fit, using the user's preferred range [preferredBudgetMin, budgetMax]:
     * <ul>
     *   <li>no preferred minimum -> 100 for any affordable price</li>
     *   <li>price within the range -> 100 (exactly what the user asked for)</li>
     *   <li>price below preferredBudgetMin -> proportional: 100 * price / preferredBudgetMin
     *       (e.g. min $20,000, price $15,000 -> 75)</li>
     *   <li>price above budgetMax -> 0 (normally unreachable: CarFilter removes these;
     *       kept so the scorer is safe when called on its own)</li>
     * </ul>
     */
    private double scoreBudgetFit(Car car, UserPreferences prefs) {
        BigDecimal price = car.getEffectivePrice(currentYear);
        BigDecimal max = prefs.getBudgetMax();
        BigDecimal min = prefs.getPreferredBudgetMin();

        if (price.compareTo(max) > 0) {
            return 0;
        }
        if (min == null || price.compareTo(min) >= 0) {
            return 100;
        }
        // Here price < min, so min > 0 and the division is safe.
        return clamp(price.doubleValue() / min.doubleValue() * 100);
    }

    /**
     * Fuel economy (the city/highway average, {@link Car#getMpgAverage()}), against the preferred minimum MPG if
     * there is one. Only called for a car with MPG:
     * <ul>
     *   <li>no preference -> combined MPG scaled from 15 (0) to 60 (100)</li>
     *   <li>at or above the preferred minimum -> 70, plus 2 per MPG above it (max 100)</li>
     *   <li>below the preferred minimum -> 70 * actual / minimum, so it always scores
     *       less than a car that meets the preference</li>
     * </ul>
     */
    private double scoreFuelEconomy(Car car, UserPreferences prefs) {
        Integer preferredMin = prefs.getPreferredMinMpg();
        if (preferredMin == null) {
            return scaleMpg(car.getMpgAverage(), 15, 60);
        }
        int actual = car.getMpgAverage();
        if (actual >= preferredMin) {
            return clamp(70 + (actual - preferredMin) * 2.0);
        }
        return clamp(70.0 * actual / preferredMin);
    }

    /**
     * Performance:
     * <ul>
     *   <li>no preferred range -> horsepower scaled from 100 hp (0) to 500 hp (100), like the
     *       MPG scale for fuel economy, so a performance rating can tell cars apart</li>
     *   <li>preferred range -> 100 inside it, proportional falloff outside it</li>
     * </ul>
     */
    private double scorePerformance(Car car, UserPreferences prefs) {
        Integer minHp = prefs.getPreferredMinHorsepower();
        Integer maxHp = prefs.getPreferredMaxHorsepower();
        int hp = car.getHorsepower();

        if (minHp == null && maxHp == null) {
            return clamp((hp - 100) * 100.0 / (500 - 100));
        }

        if (minHp != null && maxHp != null) {
            if (hp >= minHp && hp <= maxHp) {
                return 100;
            }
            if (hp < minHp) {
                return clamp(hp * 100.0 / minHp);
            }
            return clamp(100 - (hp - maxHp) * 100.0 / maxHp);
        }

        if (minHp != null) {
            return hp >= minHp ? 100 : clamp(hp * 100.0 / minHp);
        }

        return hp <= maxHp ? 100 : clamp(100 - (hp - maxHp) * 100.0 / maxHp);
    }

    /** Only called when the user has a drivetrain or transmission preference (see applicableCriteria). */
    private double scoreDrivetrainTransmission(Car car, UserPreferences prefs) {
        boolean hasDrivetrainPref = !prefs.getPreferredDrivetrains().isEmpty();
        boolean hasTransmissionPref = !prefs.getPreferredTransmissions().isEmpty();

        double score = 0;
        int factors = 0;

        if (hasDrivetrainPref) {
            score += prefs.getPreferredDrivetrains().contains(car.getDrivetrain()) ? 100 : 30;
            factors++;
        }
        if (hasTransmissionPref) {
            score += prefs.getPreferredTransmissions().contains(car.getTransmission()) ? 100 : 30;
            factors++;
        }

        return score / factors;
    }

    private double scoreAftermarket(Car car, UserPreferences prefs) {
        double base = car.getAftermarketSupport().doubleValue();
        VehicleUseCase primary = prefs.getPrimaryUseCase();
        if (primary == VehicleUseCase.PROJECT || primary == VehicleUseCase.RACE
                || primary == VehicleUseCase.SHOW_CAR) {
            return Math.min(100, base * 1.15);
        }
        return base;
    }

    private double scaleMpg(int mpg, int min, int max) {
        return clamp((mpg - min) * 100.0 / (max - min));
    }

    private double clamp(double value) {
        return Math.max(0, Math.min(100, value));
    }
}
