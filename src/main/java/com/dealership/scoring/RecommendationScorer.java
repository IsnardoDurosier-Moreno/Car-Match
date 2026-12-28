package com.dealership.scoring;

import com.dealership.model.Car;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.usecase.UseCaseScorer;

import java.math.BigDecimal;
import java.time.Year;
import java.util.EnumMap;
import java.util.EnumSet;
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
     * Weighted sum of the per-criterion sub-scores (each 0-100). Weights come from the
     * user's importance ratings (see ScoringWeights), so the result is also 0-100.
     * Only applicable criteria are scored and weighted (see {@link #applicableCriteria}).
     */
    public double score(Car car, UserPreferences prefs) {
        return scoreWithBreakdown(car, prefs).total();
    }

    /**
     * The same calculation as {@link #score}, but keeps each applicable criterion's
     * sub-score, weight, and contribution instead of only the total.
     */
    public ScoreBreakdown scoreWithBreakdown(Car car, UserPreferences prefs) {
        Set<Criterion> applicable = applicableCriteria(prefs);
        applicable.removeAll(unassessedCriteria(car));
        ScoringWeights weights = ScoringWeights.from(prefs.getImportance(), applicable);

        Map<Criterion, CriterionScore> scores = new EnumMap<>(Criterion.class);
        for (Criterion criterion : applicable) {
            double subScore = scoreCriterion(criterion, car, prefs);
            scores.put(criterion, new CriterionScore(criterion, subScore, weights.get(criterion)));
        }
        return new ScoreBreakdown(scores);
    }

    /**
     * A criterion counts only if it can tell cars apart for this user:
     * <ul>
     *   <li>DRIVETRAIN_TRANSMISSION: only with a preferred drivetrain or transmission
     *       (otherwise every car would get the same score)</li>
     *   <li>PERFORMANCE: only if the user rated it above 0 or set a preferred horsepower range
     *       (so users who never mentioned power aren't scored on it)</li>
     *   <li>everything else: always</li>
     * </ul>
     */
    Set<Criterion> applicableCriteria(UserPreferences prefs) {
        Set<Criterion> applicable = EnumSet.allOf(Criterion.class);

        boolean hasDrivetrainOrTransmissionPref = !prefs.getPreferredDrivetrains().isEmpty()
                || !prefs.getPreferredTransmissions().isEmpty();
        if (!hasDrivetrainOrTransmissionPref) {
            applicable.remove(Criterion.DRIVETRAIN_TRANSMISSION);
        }

        boolean hasHorsepowerPref = prefs.getPreferredMinHorsepower() != null
                || prefs.getPreferredMaxHorsepower() != null;
        boolean ratedPerformance = prefs.getImportance().getOrDefault(Criterion.PERFORMANCE, 0) > 0;
        if (!hasHorsepowerPref && !ratedPerformance) {
            applicable.remove(Criterion.PERFORMANCE);
        }

        return applicable;
    }

    /**
     * Criteria this car can't be scored on because its human-reviewed score doesn't exist yet. They are left out
     * for this car only, and the remaining weights are rescaled, the same as any criterion that can't tell cars
     * apart. No placeholder value is ever used instead (see CURATION.md).
     */
    static Set<Criterion> unassessedCriteria(Car car) {
        Set<Criterion> missing = EnumSet.noneOf(Criterion.class);
        if (car.getReliabilityScore() == null) {
            missing.add(Criterion.RELIABILITY);
        }
        if (car.getAftermarketSupport() == null) {
            missing.add(Criterion.AFTERMARKET);
        }
        return missing;
    }

    private double scoreCriterion(Criterion criterion, Car car, UserPreferences prefs) {
        return switch (criterion) {
            case BUDGET -> scoreBudgetFit(car, prefs);
            case FUEL_ECONOMY -> scoreFuelEconomy(car, prefs);
            case PERFORMANCE -> scorePerformance(car, prefs);
            case DRIVETRAIN_TRANSMISSION -> scoreDrivetrainTransmission(car, prefs);
            case USE_CASE -> useCaseScorer.scoreForAllUseCases(
                    car, prefs.getPrimaryUseCase(), prefs.getSecondaryUseCases());
            case RELIABILITY -> car.getReliabilityScore();
            case AFTERMARKET -> scoreAftermarket(car, prefs);
        };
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
     * Fuel economy, against the preferred minimum MPG if there is one:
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
            return scaleMpg(car.getMpgCombined(), 15, 60);
        }
        int actual = car.getMpgCombined();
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
        double base = car.getAftermarketSupport();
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
