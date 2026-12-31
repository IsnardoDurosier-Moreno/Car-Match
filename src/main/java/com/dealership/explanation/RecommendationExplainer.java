package com.dealership.explanation;

import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Powertrain;
import com.dealership.model.Transmission;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.scoring.CriterionScore;
import com.dealership.scoring.ScoreBreakdown;
import com.dealership.scoring.ScoringWeights;

import java.math.BigDecimal;
import java.time.Year;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Turns a {@link ScoreBreakdown} into sentences a shopper can read.
 * <p>
 * Scoring stays pure math in {@code RecommendationScorer}; this class only reads its output.
 * <ul>
 *   <li>Only criteria with weight &gt; 0 are mentioned (the user cares about them).</li>
 *   <li><b>Strength:</b> sub-score &ge; {@link #STRENGTH_MIN}. Up to {@link #MAX_STRENGTHS},
 *       most points earned (contribution) first.</li>
 *   <li><b>Drawback:</b> sub-score &lt; {@link #DRAWBACK_BELOW}. Up to {@link #MAX_DRAWBACKS},
 *       most points lost first. Points lost = (100 - sub-score) x weight, so a weak score on
 *       something the user barely cares about ranks low.</li>
 *   <li>Scores in between are "fine" and not mentioned.</li>
 *   <li>A criterion that is not (fully) assessed is never a strength or a drawback: it has no sub-score. It gets a
 *       note instead, saying that the information is missing, not poor.</li>
 *   <li>When coverage is below 100%, the first note gives the demonstrated match, the potential (best-case) match,
 *       and the coverage.</li>
 * </ul>
 * Each car is explained on its own against the user's preferences, not compared to other cars.
 */
public class RecommendationExplainer {

    static final double STRENGTH_MIN = 80;
    static final double DRAWBACK_BELOW = 60;
    static final int MAX_STRENGTHS = 3;
    static final int MAX_DRAWBACKS = 2;

    private final int currentYear;

    /** Production use: real current year. */
    public RecommendationExplainer() {
        this(Year.now().getValue());
    }

    /** Use the same year as the scorer, so the stated price matches the scored price. */
    public RecommendationExplainer(int currentYear) {
        this.currentYear = currentYear;
    }

    public Explanation explain(Car car, UserPreferences prefs, ScoreBreakdown breakdown) {
        List<CriterionScore> counted = breakdown.criteria().stream()
                .filter(score -> score.weight() > 0 && score.isAssessed())
                .toList();

        List<String> strengths = counted.stream()
                .filter(score -> score.subScore() >= STRENGTH_MIN)
                .sorted(Comparator.comparingDouble(CriterionScore::contribution).reversed())
                .limit(MAX_STRENGTHS)
                .map(score -> describe(score, car, prefs, true))
                .toList();

        List<String> drawbacks = counted.stream()
                .filter(score -> score.subScore() < DRAWBACK_BELOW)
                .sorted(Comparator.comparingDouble(RecommendationExplainer::pointsLost).reversed())
                .limit(MAX_DRAWBACKS)
                .map(score -> describe(score, car, prefs, false))
                .toList();

        return new Explanation(strengths, drawbacks, notes(car, prefs, breakdown));
    }

    /**
     * What the match could not measure. Only criteria the user gave weight to are mentioned: one rated 0 changes
     * nothing. The wording keeps missing information apart from a poor score.
     */
    static List<String> notes(Car car, UserPreferences prefs, ScoreBreakdown breakdown) {
        List<String> notes = new ArrayList<>();
        if (!breakdown.isComplete()) {
            notes.addAll(missingInformation(car, prefs, breakdown));
        }
        // Preliminary EPA figures in use are always flagged (owner's wording, 2026-12-29).
        if (car.getMpgAverage() != null && car.getFuelEconomyProvenance() != null
                && car.getFuelEconomyProvenance().isPreliminary()) {
            notes.add(PRELIMINARY_FIGURES);
        }
        return notes;
    }

    /** The owner's wording (2026-12-29) for a fuel-efficiency criterion that is not assessed. */
    static final String UNVERIFIED_POWERTRAIN =
            "Fuel efficiency has not been assessed because the vehicle's powertrain has not been verified.";
    static final String ELECTRIC_NOT_COMPARED = "Fuel efficiency has not been assessed under the current matching "
            + "model. Electric efficiency is recorded separately and is not compared directly with gasoline MPG.";
    static final String NO_VERIFIED_MPG =
            "Fuel efficiency has not been assessed because verified gasoline MPG is unavailable.";
    static final String PRELIMINARY_FIGURES = "These are preliminary EPA figures and may be revised.";

    /** Which of the three sentences applies: it depends on the verified powertrain. */
    static String fuelEfficiencyNotAssessed(Car car) {
        Powertrain powertrain = car.getPowertrain();
        if (powertrain == null) {
            return UNVERIFIED_POWERTRAIN;
        }
        return powertrain.usesGasolineMpg() ? NO_VERIFIED_MPG : ELECTRIC_NOT_COMPARED;
    }

    private static List<String> missingInformation(Car car, UserPreferences prefs, ScoreBreakdown breakdown) {
        List<String> notes = new ArrayList<>();
        notes.add(String.format(Locale.US,
                "%.1f%% demonstrated match. Best case %.1f%% if every missing assessment turned out as favourably as "
                        + "possible; that is a possibility, not a prediction. %.1f%% of your weighted priorities "
                        + "are assessed",
                breakdown.total(), breakdown.potential(), breakdown.coverage()));
        for (CriterionScore score : breakdown.criteria()) {
            if (score.weight() == 0 || score.isAssessed()) {
                continue;
            }
            if (score.assessment() == CriterionScore.Assessment.PARTLY_ASSESSED) {
                notes.add(partlyAssessed(car, prefs));
            } else if (score.criterion() == Criterion.FUEL_ECONOMY) {
                notes.add(fuelEfficiencyNotAssessed(car));
            } else {
                notes.add(reviewedName(score) + " not yet assessed. This is missing information, not a low score: "
                        + "it adds no points to the demonstrated match (" + importance(prefs, score) + ")");
            }
        }
        return notes;
    }

    /** The owner's wording (2026-12-29) when daily driving, primary or secondary, lacks verified gasoline MPG. */
    static final String DAILY_DRIVING_FUEL_NOT_ASSESSED =
            "Fit for daily driving is only partly assessed because fuel efficiency has not been assessed.";
    /** The same, when aftermarket support (PROJECT or SHOW_CAR) is also missing. */
    static final String DAILY_DRIVING_AFTERMARKET_AND_FUEL_NOT_ASSESSED = "Fit for daily driving is only partly "
            + "assessed because aftermarket support and fuel efficiency have not been assessed.";

    /**
     * Why the use-case fit is only partly assessed. Missing fuel efficiency only matters through daily driving, so it
     * gets the owner's daily-driving sentence whether daily driving is the primary or a secondary use case; missing
     * aftermarket support alone keeps its existing sentence. Only the wording depends on this, never the score.
     */
    private static String partlyAssessed(Car car, UserPreferences prefs) {
        Set<VehicleUseCase> useCases = EnumSet.of(prefs.getPrimaryUseCase());
        if (prefs.getSecondaryUseCases() != null) {
            useCases.addAll(prefs.getSecondaryUseCases());
        }
        boolean aftermarketMissing = car.getAftermarketSupport() == null
                && (useCases.contains(VehicleUseCase.PROJECT) || useCases.contains(VehicleUseCase.SHOW_CAR));
        boolean fuelMissing = car.getMpgAverage() == null && useCases.contains(VehicleUseCase.DAILY_DRIVING);
        if (fuelMissing) {
            return aftermarketMissing ? DAILY_DRIVING_AFTERMARKET_AND_FUEL_NOT_ASSESSED
                    : DAILY_DRIVING_FUEL_NOT_ASSESSED;
        }
        return "Fit for " + name(prefs.getPrimaryUseCase()) + " is only partly assessed: aftermarket support is not "
                + "assessed yet, so only the known parts add points";
    }

    private static String reviewedName(CriterionScore score) {
        return score.criterion() == Criterion.RELIABILITY
                ? "Reliability" : "Aftermarket support";
    }

    private static String importance(UserPreferences prefs, CriterionScore score) {
        Integer rating = prefs.getImportance().get(score.criterion());
        if (rating != null) {
            return "you rated it " + rating + "/10";
        }
        return "default importance "
                + ScoringWeights.DEFAULT_IMPORTANCE.get(score.criterion()) + "/10";
    }

    /** Points the car missed on this criterion: (100 - sub-score) x weight. */
    static double pointsLost(CriterionScore score) {
        return (100 - score.subScore()) * score.weight();
    }

    private String describe(CriterionScore score, Car car, UserPreferences prefs, boolean strength) {
        return switch (score.criterion()) {
            case BUDGET -> describeBudget(car, prefs, strength);
            case FUEL_ECONOMY -> describeFuelEconomy(car, prefs);
            case PERFORMANCE -> describePerformance(car, prefs, strength);
            case DRIVETRAIN_TRANSMISSION -> describeDrivetrainTransmission(car, prefs);
            case USE_CASE -> (strength ? "Strong" : "Weak") + " fit for " + name(prefs.getPrimaryUseCase());
            case RELIABILITY -> "Reliability " + ScoreText.of(car.getReliabilityScore()) + "/100";
            case AFTERMARKET -> "Aftermarket support " + ScoreText.of(car.getAftermarketSupport()) + "/100";
        };
    }

    /**
     * A price slightly under the preferred minimum can still score as a strength (e.g. 97.5),
     * so it is then worded as "just under" rather than as a complaint.
     */
    private String describeBudget(Car car, UserPreferences prefs, boolean strength) {
        BigDecimal price = car.getEffectivePrice(currentYear);
        BigDecimal min = prefs.getPreferredBudgetMin();
        BigDecimal max = prefs.getBudgetMax();
        String priced = "Priced at " + money(price);

        if (price.compareTo(max) > 0) {
            return priced + ", above your " + money(max) + " budget";
        }
        if (min == null) {
            return priced + ", within your " + money(max) + " budget";
        }
        if (price.compareTo(min) < 0) {
            return priced + (strength ? ", just under" : ", below") + " your preferred minimum of " + money(min);
        }
        return priced + ", inside your " + money(min) + "-" + money(max) + " range";
    }

    /**
     * Only for an assessed criterion, so MPG is known. The figure is the city/highway average, so it is never called
     * "combined": that word is kept for EPA's official combined MPG (the API's {@code mpgCombined}).
     */
    private String describeFuelEconomy(Car car, UserPreferences prefs) {
        int mpg = car.getMpgAverage();
        Integer preferred = prefs.getPreferredMinMpg();
        String base = mpg + " mpg (average of city and highway ratings)";

        if (preferred == null) {
            return base;
        }
        if (mpg < preferred) {
            return base + ", below your preferred " + preferred;
        }
        return base + ", meets your preferred " + preferred;
    }

    /** Like budget: slightly outside the range can still be a strength, worded "just under/over". */
    private String describePerformance(Car car, UserPreferences prefs, boolean strength) {
        int hp = car.getHorsepower();
        Integer min = prefs.getPreferredMinHorsepower();
        Integer max = prefs.getPreferredMaxHorsepower();
        String base = hp + " hp";

        if (min != null && hp < min) {
            return base + (strength ? ", just under" : ", below") + " your preferred minimum of " + min + " hp";
        }
        if (max != null && hp > max) {
            return base + (strength ? ", just over" : ", above") + " your preferred maximum of " + max + " hp";
        }
        if (min != null && max != null) {
            return base + ", inside your preferred " + min + "-" + max + " hp";
        }
        if (min != null) {
            return base + ", at or above your preferred minimum of " + min + " hp";
        }
        if (max != null) {
            return base + ", at or below your preferred maximum of " + max + " hp";
        }
        return base;
    }

    /** Only called when the criterion is applicable, i.e. the user prefers a drivetrain or transmission. */
    private String describeDrivetrainTransmission(Car car, UserPreferences prefs) {
        List<String> parts = new ArrayList<>();
        if (!prefs.getPreferredDrivetrains().isEmpty()) {
            boolean preferred = prefs.getPreferredDrivetrains().contains(car.getDrivetrain());
            parts.add(name(car.getDrivetrain()) + (preferred ? " is" : " is not")
                    + " one of your preferred drivetrains");
        }
        if (!prefs.getPreferredTransmissions().isEmpty()) {
            boolean preferred = prefs.getPreferredTransmissions().contains(car.getTransmission());
            parts.add(name(car.getTransmission()) + (preferred ? " is" : " is not")
                    + " one of your preferred transmissions");
        }
        return String.join("; ", parts);
    }

    private static String money(BigDecimal amount) {
        return String.format(Locale.US, "$%,.0f", amount);
    }

    private static String name(VehicleUseCase useCase) {
        return useCase.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static String name(Drivetrain drivetrain) {
        return drivetrain == Drivetrain.FOUR_WD ? "4WD" : drivetrain.name();
    }

    private static String name(Transmission transmission) {
        return switch (transmission) {
            case MANUAL -> "Manual";
            case AUTOMATIC -> "Automatic";
            case CVT, DCT -> transmission.name();
        };
    }
}
