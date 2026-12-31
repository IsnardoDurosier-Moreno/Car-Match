package com.dealership.explanation;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.scoring.CriterionScore;
import com.dealership.scoring.ScoreBreakdown;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Breakdowns are built by hand here, so these tests check the explainer alone
 * (selection and wording), independent of the scorer's formulas.
 */
class RecommendationExplainerTest {

    private RecommendationExplainer explainer;

    @BeforeEach
    void setUp() {
        explainer = new RecommendationExplainer(2026); // 2024 cars are used, 2026 cars are new
    }

    // 2024 Civic: used price $22,000, 37 mpg (city/highway average), 158 hp, reliability 88, FWD/CVT, aftermarket 72.
    private Car civic() {
        return civic(2024, 22000);
    }

    private Car civic(int year, int usedPrice) {
        return new Car("c-explain", "Honda", "Civic", "Base", year, BodyStyle.SEDAN,
                BigDecimal.valueOf(24500), BigDecimal.valueOf(usedPrice),
                158, 37, 37, BigDecimal.valueOf(88), Drivetrain.FWD, 4, Transmission.CVT,
                BigDecimal.valueOf(72), false, 500, 5);
    }

    private UserPreferences.Builder prefs() {
        return UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING);
    }

    /** Triples of (criterion, subScore, weight). */
    private ScoreBreakdown breakdown(Object... criterionAndScores) {
        Map<Criterion, CriterionScore> scores = new EnumMap<>(Criterion.class);
        for (int i = 0; i < criterionAndScores.length; i += 3) {
            Criterion c = (Criterion) criterionAndScores[i];
            double subScore = ((Number) criterionAndScores[i + 1]).doubleValue();
            double weight = ((Number) criterionAndScores[i + 2]).doubleValue();
            scores.put(c, new CriterionScore(c, subScore, weight));
        }
        return new ScoreBreakdown(scores);
    }

    /** The single sentence for one criterion, mentioned as a strength (sub-score 100, weight 1). */
    private String strengthText(Criterion criterion, Car car, UserPreferences prefs) {
        return explainer.explain(car, prefs, breakdown(criterion, 100, 1.0)).strengths().get(0);
    }

    /** The single sentence for one criterion, mentioned as a drawback (sub-score 0, weight 1). */
    private String drawbackText(Criterion criterion, Car car, UserPreferences prefs) {
        return explainer.explain(car, prefs, breakdown(criterion, 0, 1.0)).drawbacks().get(0);
    }

    // ---- Selection ----

    @Test
    void strengthsAreOrderedByPointsEarnedAndLimitedToThree() {
        // Contributions: budget 100 x 0.3 = 30, use case 85 x 0.3 = 25.5, reliability 90 x 0.2 = 18,
        // aftermarket 95 x 0.1 = 9.5 (4th, cut by the limit). Fuel 70 is "fine": not mentioned.
        ScoreBreakdown b = breakdown(
                Criterion.BUDGET, 100, 0.3,
                Criterion.FUEL_ECONOMY, 70, 0.1,
                Criterion.USE_CASE, 85, 0.3,
                Criterion.RELIABILITY, 90, 0.2,
                Criterion.AFTERMARKET, 95, 0.1);

        Explanation e = explainer.explain(civic(), prefs().build(), b);

        assertEquals(List.of(
                "Priced at $22,000, inside your $20,000-$30,000 range",
                "Strong fit for daily driving",
                "Reliability 88/100"), e.strengths());
        assertEquals(List.of(), e.drawbacks());
    }

    @Test
    void drawbacksAreOrderedByPointsLostAndLimitedToTwo() {
        // Points lost = (100 - sub-score) x weight:
        // use case (100 - 50) x 0.5 = 25, reliability (100 - 55) x 0.35 = 15.75,
        // fuel (100 - 40) x 0.1 = 6 (3rd, cut), aftermarket (100 - 10) x 0.05 = 4.5.
        // Aftermarket has the lowest sub-score but the user barely cares, so it ranks last.
        ScoreBreakdown b = breakdown(
                Criterion.FUEL_ECONOMY, 40, 0.1,
                Criterion.USE_CASE, 50, 0.5,
                Criterion.RELIABILITY, 55, 0.35,
                Criterion.AFTERMARKET, 10, 0.05);

        Explanation e = explainer.explain(civic(), prefs().build(), b);

        assertEquals(List.of("Weak fit for daily driving", "Reliability 88/100"), e.drawbacks());
        assertEquals(List.of(), e.strengths());
    }

    @Test
    void criteriaWithWeightZeroAreNeverMentioned() {
        ScoreBreakdown b = breakdown(
                Criterion.BUDGET, 100, 0.0,
                Criterion.AFTERMARKET, 0, 0.0,
                Criterion.RELIABILITY, 100, 1.0);

        Explanation e = explainer.explain(civic(), prefs().build(), b);

        assertEquals(List.of("Reliability 88/100"), e.strengths());
        assertEquals(List.of(), e.drawbacks());
    }

    @Test
    void thresholdsAre80ForStrengthsAndBelow60ForDrawbacks() {
        ScoreBreakdown b = breakdown(
                Criterion.BUDGET, 80, 0.25,         // exactly 80 -> strength
                Criterion.FUEL_ECONOMY, 79.9, 0.25, // fine
                Criterion.RELIABILITY, 60, 0.25,    // exactly 60 -> fine
                Criterion.AFTERMARKET, 59.9, 0.25); // drawback

        Explanation e = explainer.explain(civic(), prefs().build(), b);

        assertEquals(List.of("Priced at $22,000, inside your $20,000-$30,000 range"), e.strengths());
        assertEquals(List.of("Aftermarket support 72/100"), e.drawbacks());
    }

    // ---- Wording ----

    @Test
    void budgetSentences() {
        assertEquals("Priced at $15,000, below your preferred minimum of $20,000",
                drawbackText(Criterion.BUDGET, civic(2024, 15000), prefs().build()));
        // Slightly under the minimum still scores high (97.5), so as a strength it isn't worded as a complaint.
        assertEquals("Priced at $19,500, just under your preferred minimum of $20,000",
                strengthText(Criterion.BUDGET, civic(2024, 19500), prefs().build()));

        UserPreferences noMin = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();
        assertEquals("Priced at $22,000, within your $30,000 budget",
                strengthText(Criterion.BUDGET, civic(), noMin));

        // A 2026 car is new in 2026, so the stated price is the MSRP, matching the scorer.
        assertEquals("Priced at $24,500, inside your $20,000-$30,000 range",
                strengthText(Criterion.BUDGET, civic(2026, 22000), prefs().build()));
    }

    @Test
    void fuelEconomySentences() {
        // The city/highway average is never called "combined": that word is kept for EPA's official figure.
        assertEquals("37 mpg (average of city and highway ratings)", strengthText(Criterion.FUEL_ECONOMY, civic(), prefs().build()));
        assertEquals("37 mpg (average of city and highway ratings), meets your preferred 35",
                strengthText(Criterion.FUEL_ECONOMY, civic(), prefs().preferredMinMpg(35).build()));
        assertEquals("37 mpg (average of city and highway ratings), below your preferred 40",
                strengthText(Criterion.FUEL_ECONOMY, civic(), prefs().preferredMinMpg(40).build()));
    }

    @Test
    void performanceSentences() {
        assertEquals("158 hp", strengthText(Criterion.PERFORMANCE, civic(), prefs().build()));
        assertEquals("158 hp, inside your preferred 150-250 hp", strengthText(Criterion.PERFORMANCE, civic(),
                prefs().preferredMinHorsepower(150).preferredMaxHorsepower(250).build()));
        assertEquals("158 hp, below your preferred minimum of 200 hp", drawbackText(Criterion.PERFORMANCE, civic(),
                prefs().preferredMinHorsepower(200).build()));
        assertEquals("158 hp, above your preferred maximum of 150 hp", drawbackText(Criterion.PERFORMANCE, civic(),
                prefs().preferredMaxHorsepower(150).build()));
        assertEquals("158 hp, just under your preferred minimum of 165 hp", strengthText(Criterion.PERFORMANCE,
                civic(), prefs().preferredMinHorsepower(165).build()));
        assertEquals("158 hp, just over your preferred maximum of 150 hp", strengthText(Criterion.PERFORMANCE,
                civic(), prefs().preferredMaxHorsepower(150).build()));
        assertEquals("158 hp, at or above your preferred minimum of 150 hp", strengthText(Criterion.PERFORMANCE,
                civic(), prefs().preferredMinHorsepower(150).build()));
        assertEquals("158 hp, at or below your preferred maximum of 200 hp", strengthText(Criterion.PERFORMANCE,
                civic(), prefs().preferredMaxHorsepower(200).build()));
    }

    @Test
    void drivetrainAndTransmissionSentence() {
        UserPreferences p = prefs()
                .preferredDrivetrains(Set.of(Drivetrain.AWD, Drivetrain.FOUR_WD))
                .preferredTransmissions(Set.of(Transmission.CVT))
                .build();

        assertEquals("FWD is not one of your preferred drivetrains; CVT is one of your preferred transmissions",
                strengthText(Criterion.DRIVETRAIN_TRANSMISSION, civic(), p));
    }

    @Test
    void useCaseReliabilityAndAftermarketSentences() {
        UserPreferences showCar = prefs().primaryUseCase(VehicleUseCase.SHOW_CAR).build();
        assertEquals("Strong fit for show car", strengthText(Criterion.USE_CASE, civic(), showCar));
        assertEquals(List.of("Weak fit for show car"),
                explainer.explain(civic(), showCar, breakdown(Criterion.USE_CASE, 20, 1.0)).drawbacks());

        assertEquals("Reliability 88/100", strengthText(Criterion.RELIABILITY, civic(), prefs().build()));
        assertEquals("Aftermarket support 72/100", strengthText(Criterion.AFTERMARKET, civic(), prefs().build()));
    }
}
