package com.dealership.scoring;

import com.dealership.model.Car;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.usecase.UseCaseScorer;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Year;
import java.util.EnumMap;
import java.util.Map;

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

    /**
     * Weighted sum of the per-criterion sub-scores (each 0-100). Weights come from the
     * user's importance ratings (see ScoringWeights), so the result is also 0-100.
     */
    public double score(Car car, UserPreferences prefs) {
        ScoringWeights weights = ScoringWeights.from(prefs.getImportance());
        Map<Criterion, Double> subScores = scoreEachCriterion(car, prefs);

        double total = 0;
        for (Criterion criterion : Criterion.values()) {
            total += subScores.get(criterion) * weights.get(criterion);
        }

        return BigDecimal.valueOf(total)
                .setScale(1, RoundingMode.HALF_UP)
                .doubleValue();
    }

    private Map<Criterion, Double> scoreEachCriterion(Car car, UserPreferences prefs) {
        Map<Criterion, Double> scores = new EnumMap<>(Criterion.class);
        scores.put(Criterion.BUDGET, scoreBudgetFit(car, prefs));
        scores.put(Criterion.FUEL_ECONOMY, scoreFuelEconomy(car, prefs));
        scores.put(Criterion.PERFORMANCE, scorePerformance(car, prefs));
        scores.put(Criterion.DRIVETRAIN_TRANSMISSION, scoreDrivetrainTransmission(car, prefs));
        scores.put(Criterion.USE_CASE, useCaseScorer.scoreForAllUseCases(
                car, prefs.getPrimaryUseCase(), prefs.getSecondaryUseCases()));
        scores.put(Criterion.RELIABILITY, (double) car.getReliabilityScore());
        scores.put(Criterion.AFTERMARKET, scoreAftermarket(car, prefs));
        return scores;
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

    private double scoreDrivetrainTransmission(Car car, UserPreferences prefs) {
        boolean hasDrivetrainPref = !prefs.getPreferredDrivetrains().isEmpty();
        boolean hasTransmissionPref = !prefs.getPreferredTransmissions().isEmpty();

        if (!hasDrivetrainPref && !hasTransmissionPref) {
            return 75;
        }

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
