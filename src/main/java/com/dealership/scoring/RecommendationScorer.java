package com.dealership.scoring;

import com.dealership.model.Car;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.usecase.UseCaseScorer;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Year;

public class RecommendationScorer {

    private final ScoringWeights weights;
    private final UseCaseScorer useCaseScorer;
    private final int currentYear;

    /** Production use: default weights, real current year. */
    public RecommendationScorer() {
        this(Year.now().getValue());
    }

    /** Tests can fix the year so prices (new vs used) don't change over time. */
    public RecommendationScorer(int currentYear) {
        this(ScoringWeights.defaults(), new UseCaseScorer(), currentYear);
    }

    public RecommendationScorer(ScoringWeights weights, UseCaseScorer useCaseScorer) {
        this(weights, useCaseScorer, Year.now().getValue());
    }

    public RecommendationScorer(ScoringWeights weights, UseCaseScorer useCaseScorer, int currentYear) {
        this.weights = weights;
        this.useCaseScorer = useCaseScorer;
        this.currentYear = currentYear;
    }

    public double score(Car car, UserPreferences prefs) {
        double budgetScore = scoreBudgetFit(car, prefs);
        double fuelScore = scoreFuelEconomy(car, prefs);
        double performanceScore = scorePerformance(car, prefs);
        double drivetrainScore = scoreDrivetrainTransmission(car, prefs);
        double useCaseScore = useCaseScorer.scoreForAllUseCases(
                car, prefs.getPrimaryUseCase(), prefs.getSecondaryUseCases());
        double reliabilityScore = car.getReliabilityScore();
        double aftermarketScore = scoreAftermarket(car, prefs);

        double total = budgetScore * weights.getBudgetFit()
                + fuelScore * weights.getFuelEconomy()
                + performanceScore * weights.getPerformance()
                + drivetrainScore * weights.getDrivetrainTransmission()
                + useCaseScore * weights.getUseCaseSuitability()
                + reliabilityScore * weights.getReliability()
                + aftermarketScore * weights.getAftermarketSupport();

        return BigDecimal.valueOf(total)
                .setScale(1, RoundingMode.HALF_UP)
                .doubleValue();
    }

    private double scoreBudgetFit(Car car, UserPreferences prefs) {
        BigDecimal price = car.getEffectivePrice(currentYear);
        BigDecimal max = prefs.getBudgetMax();
        BigDecimal min = prefs.getBudgetMin();

        if (max.compareTo(BigDecimal.ZERO) <= 0) {
            return 50;
        }

        double ratio = price.doubleValue() / max.doubleValue();
        double sweetSpotLow = 0.70;
        double sweetSpotHigh = 0.90;

        if (ratio >= sweetSpotLow && ratio <= sweetSpotHigh) {
            return 100;
        }
        if (ratio < sweetSpotLow) {
            return clamp(ratio / sweetSpotLow * 100);
        }
        if (ratio <= 1.0) {
            return clamp(100 - (ratio - sweetSpotHigh) / (1.0 - sweetSpotHigh) * 30);
        }

        BigDecimal range = max.subtract(min);
        if (range.compareTo(BigDecimal.ZERO) <= 0) {
            return 0;
        }
        BigDecimal over = price.subtract(max);
        return clamp(100 - over.divide(range, 4, RoundingMode.HALF_UP).doubleValue() * 100);
    }

    private double scoreFuelEconomy(Car car, UserPreferences prefs) {
        if (prefs.getMinMpg() == null) {
            return scaleMpg(car.getMpgCombined(), 15, 60);
        }
        int minMpg = prefs.getMinMpg();
        int actual = car.getMpgCombined();
        if (actual >= minMpg) {
            return clamp(70 + (actual - minMpg) * 2.0);
        }
        return clamp(actual * 100.0 / minMpg);
    }

    private double scorePerformance(Car car, UserPreferences prefs) {
        Integer minHp = prefs.getMinHorsepower();
        Integer maxHp = prefs.getMaxHorsepower();

        if (minHp == null && maxHp == null) {
            return 70;
        }

        int hp = car.getHorsepower();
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
