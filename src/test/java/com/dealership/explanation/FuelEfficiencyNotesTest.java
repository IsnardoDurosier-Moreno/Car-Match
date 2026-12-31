package com.dealership.explanation;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.FuelEconomyProvenance;
import com.dealership.model.Powertrain;
import com.dealership.model.Transmission;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.scoring.CriterionScore;
import com.dealership.scoring.RecommendationScorer;
import com.dealership.usecase.UseCaseScorer;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The owner's exact sentences (2026-12-29) for fuel efficiency that is not assessed, and for preliminary figures. */
class FuelEfficiencyNotesTest {

    private static final int YEAR = 2026;
    private static final FuelEconomyProvenance PRELIMINARY = new FuelEconomyProvenance("FUELECONOMY_GOV_LIVE",
            "AS_PUBLISHED", "PRELIMINARY", null, OffsetDateTime.parse("2026-12-28T12:00:00Z"), null);
    private static final FuelEconomyProvenance FINAL = new FuelEconomyProvenance("FUELECONOMY_GOV_LIVE",
            "AS_PUBLISHED", "FINAL", null, OffsetDateTime.parse("2026-12-28T12:00:00Z"), null);

    private static final UserPreferences PREFS = UserPreferences.builder().budgetMax(BigDecimal.valueOf(80000))
            .importance(Criterion.FUEL_ECONOMY, 8).primaryUseCase(VehicleUseCase.STORAGE).build();

    private static Car car(Integer mpg, Powertrain powertrain, Integer official, FuelEconomyProvenance provenance) {
        return new Car("t1", "Make", "Model", "Base", 2022, BodyStyle.SEDAN, BigDecimal.valueOf(30000),
                BigDecimal.valueOf(25000), 200, mpg, mpg, BigDecimal.valueOf(80),
                Drivetrain.FWD, 4, Transmission.CVT, BigDecimal.valueOf(50), false, 400, 5,
                powertrain, official, provenance);
    }

    private static List<String> notes(Car car, UserPreferences prefs) {
        RecommendationScorer scorer = new RecommendationScorer(YEAR);
        return new RecommendationExplainer(YEAR).explain(car, prefs, scorer.scoreWithBreakdown(car, prefs)).notes();
    }

    @Test
    void theSentencesAreTheOwnersWording() {
        assertEquals("Fuel efficiency has not been assessed because the vehicle's powertrain has not been verified.",
                RecommendationExplainer.UNVERIFIED_POWERTRAIN);
        assertEquals("Fuel efficiency has not been assessed under the current matching model. Electric efficiency is "
                + "recorded separately and is not compared directly with gasoline MPG.",
                RecommendationExplainer.ELECTRIC_NOT_COMPARED);
        assertEquals("Fuel efficiency has not been assessed because verified gasoline MPG is unavailable.",
                RecommendationExplainer.NO_VERIFIED_MPG);
        assertEquals("These are preliminary EPA figures and may be revised.",
                RecommendationExplainer.PRELIMINARY_FIGURES);
    }

    @Test
    void anUnverifiedPowertrainSaysSo() {
        assertTrue(notes(car(null, null, null, null), PREFS).contains(RecommendationExplainer.UNVERIFIED_POWERTRAIN));
    }

    @Test
    void electricVehiclesSayElectricEfficiencyIsNotCompared() {
        for (Powertrain electric : List.of(Powertrain.BEV, Powertrain.PHEV)) {
            List<String> notes = notes(car(null, electric, null, FINAL), PREFS);
            assertTrue(notes.contains(RecommendationExplainer.ELECTRIC_NOT_COMPARED), electric + ": " + notes);
        }
    }

    @Test
    void aGasolineVehicleWithoutMpgSaysVerifiedMpgIsUnavailable() {
        for (Powertrain gasoline : List.of(Powertrain.GASOLINE, Powertrain.CONVENTIONAL_HYBRID)) {
            List<String> notes = notes(car(null, gasoline, null, FINAL), PREFS);
            assertTrue(notes.contains(RecommendationExplainer.NO_VERIFIED_MPG), gasoline + ": " + notes);
        }
    }

    @Test
    void preliminaryFiguresInUseAreAlwaysFlagged() {
        assertTrue(notes(car(30, Powertrain.GASOLINE, 33, PRELIMINARY), PREFS)
                .contains(RecommendationExplainer.PRELIMINARY_FIGURES));
        assertFalse(notes(car(30, Powertrain.GASOLINE, 33, FINAL), PREFS)
                .contains(RecommendationExplainer.PRELIMINARY_FIGURES));
        assertFalse(notes(car(null, Powertrain.BEV, null, PRELIMINARY), PREFS)
                .contains(RecommendationExplainer.PRELIMINARY_FIGURES), "no figures in use, nothing to flag");
    }

    @Test
    void noFuelEfficiencyNoteWhenTheUserGaveItNoWeight() {
        UserPreferences noFuel = UserPreferences.builder().budgetMax(BigDecimal.valueOf(80000))
                .importance(Criterion.FUEL_ECONOMY, 0).primaryUseCase(VehicleUseCase.STORAGE).build();
        assertTrue(notes(car(null, null, null, null), noFuel).stream().noneMatch(n -> n.startsWith("Fuel efficiency")));
    }

    // --- Partly assessed use case (owner's wording, 2026-12-29) ---

    private static final String FUEL_MISSING =
            "Fit for daily driving is only partly assessed because fuel efficiency has not been assessed.";
    private static final String BOTH_MISSING = "Fit for daily driving is only partly assessed because aftermarket "
            + "support and fuel efficiency have not been assessed.";
    private static final String AFTERMARKET_MISSING = "Fit for project is only partly assessed: aftermarket support "
            + "is not assessed yet, so only the known parts add points";

    /** Use case weighted only, so the notes are about the use case. */
    private static UserPreferences useCases(VehicleUseCase primary, VehicleUseCase... secondary) {
        return UserPreferences.builder().budgetMax(BigDecimal.valueOf(80000))
                .importance(Criterion.FUEL_ECONOMY, 0).importance(Criterion.AFTERMARKET, 0)
                .importance(Criterion.USE_CASE, 8)
                .primaryUseCase(primary).secondaryUseCases(Set.of(secondary)).build();
    }

    private static Car car(Integer mpg, Integer aftermarket) {
        return new Car("t1", "Make", "Model", "Base", 2022, BodyStyle.SEDAN, BigDecimal.valueOf(30000),
                BigDecimal.valueOf(25000), 200, mpg, mpg, BigDecimal.valueOf(80), Drivetrain.FWD, 4, Transmission.CVT,
                aftermarket == null ? null : BigDecimal.valueOf(aftermarket), false, 400, 5);
    }

    /** The use-case notes: every note that starts with "Fit for". */
    private static List<String> fitNotes(Car car, UserPreferences prefs) {
        return notes(car, prefs).stream().filter(n -> n.startsWith("Fit for")).toList();
    }

    @Test
    void theOwnersSentencesForDailyDriving() {
        assertEquals(FUEL_MISSING, RecommendationExplainer.DAILY_DRIVING_FUEL_NOT_ASSESSED);
        assertEquals(BOTH_MISSING, RecommendationExplainer.DAILY_DRIVING_AFTERMARKET_AND_FUEL_NOT_ASSESSED);
    }

    @Test
    void missingFuelEfficiencyInPrimaryDailyDriving() {
        assertEquals(List.of(FUEL_MISSING), fitNotes(car(null, 50), useCases(VehicleUseCase.DAILY_DRIVING)));
    }

    @Test
    void missingFuelEfficiencyInSecondaryDailyDrivingUsesTheSameSentence() {
        UserPreferences prefs = useCases(VehicleUseCase.STORAGE, VehicleUseCase.DAILY_DRIVING);
        assertEquals(CriterionScore.Assessment.PARTLY_ASSESSED, useCaseScore(car(null, 50), prefs).assessment(),
                "a secondary daily-driving use case makes the use case partly assessed");
        assertEquals(List.of(FUEL_MISSING), fitNotes(car(null, 50), prefs));
    }

    @Test
    void missingAftermarketSupportAndFuelEfficiencyInEitherOrder() {
        assertEquals(List.of(BOTH_MISSING),
                fitNotes(car(null, null), useCases(VehicleUseCase.DAILY_DRIVING, VehicleUseCase.PROJECT)));
        assertEquals(List.of(BOTH_MISSING),
                fitNotes(car(null, null), useCases(VehicleUseCase.PROJECT, VehicleUseCase.DAILY_DRIVING)));
        assertEquals(List.of(BOTH_MISSING),
                fitNotes(car(null, null), useCases(VehicleUseCase.STORAGE, VehicleUseCase.SHOW_CAR,
                        VehicleUseCase.DAILY_DRIVING)));
    }

    @Test
    void missingAftermarketSupportAloneKeepsItsSentence() {
        assertEquals(List.of(AFTERMARKET_MISSING), fitNotes(car(30, null), useCases(VehicleUseCase.PROJECT)));
        assertEquals(List.of(AFTERMARKET_MISSING),
                fitNotes(car(30, null), useCases(VehicleUseCase.PROJECT, VehicleUseCase.DAILY_DRIVING)),
                "daily driving with known MPG adds nothing missing");
    }

    @Test
    void nothingMissingNoFitNote() {
        assertEquals(List.of(), fitNotes(car(30, 50), useCases(VehicleUseCase.DAILY_DRIVING, VehicleUseCase.PROJECT)));
        assertEquals(List.of(), fitNotes(car(null, 50), useCases(VehicleUseCase.PROJECT)),
                "missing MPG only matters through daily driving");
    }

    /** The wording never changes a score: the same use-case bounds as the scorer gives without the explainer. */
    @Test
    void theWordingLeavesTheScoreAlone() {
        UserPreferences prefs = useCases(VehicleUseCase.DAILY_DRIVING, VehicleUseCase.PROJECT);
        CriterionScore score = useCaseScore(car(null, null), prefs);
        UseCaseScorer.Bounds bounds = new UseCaseScorer().boundsForAllUseCases(car(null, null),
                VehicleUseCase.DAILY_DRIVING, Set.of(VehicleUseCase.PROJECT));
        assertEquals(bounds.demonstrated(), score.demonstratedSubScore());
        assertEquals(bounds.potential(), score.potentialSubScore());
    }

    private static CriterionScore useCaseScore(Car car, UserPreferences prefs) {
        return new RecommendationScorer(YEAR).scoreWithBreakdown(car, prefs).get(Criterion.USE_CASE).orElseThrow();
    }
}
