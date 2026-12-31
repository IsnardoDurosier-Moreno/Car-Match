package com.dealership.service;

import com.dealership.model.BodyStyle;
import com.dealership.model.CarRecommendation;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.repository.InMemoryCarRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecommendationEngineTest {

    private RecommendationEngine engine;

    @BeforeEach
    void setUp() {
        engine = new RecommendationEngine(new InMemoryCarRepository());
    }

    @Test
    void returnsSortedByMatchPercentageDescending() {
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(15000))
                .budgetMax(BigDecimal.valueOf(35000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        List<CarRecommendation> results = engine.recommend(prefs);

        assertFalse(results.isEmpty());
        for (int i = 0; i < results.size() - 1; i++) {
            assertTrue(results.get(i).getMatchPercentage()
                    >= results.get(i + 1).getMatchPercentage());
        }
    }

    @Test
    void assignsSequentialRanks() {
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(15000))
                .budgetMax(BigDecimal.valueOf(35000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        List<CarRecommendation> results = engine.recommend(prefs);

        for (int i = 0; i < results.size(); i++) {
            assertEquals(i + 1, results.get(i).getRank());
        }
    }

    @Test
    void returnsEmptyWhenNoCarsPassFilters() {
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(1000))
                .budgetMax(BigDecimal.valueOf(2000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        List<CarRecommendation> results = engine.recommend(prefs);

        assertTrue(results.isEmpty());
    }

    @Test
    void filtersByBodyStyleAndUseCase() {
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(25000))
                .budgetMax(BigDecimal.valueOf(55000))
                .vehicleTypes(Set.of(BodyStyle.TRUCK))
                .primaryUseCase(VehicleUseCase.TOWING)
                .condition(VehicleCondition.EITHER)
                .build();

        List<CarRecommendation> results = engine.recommend(prefs);

        assertFalse(results.isEmpty());
        results.forEach(r ->
                assertEquals(BodyStyle.TRUCK, r.getCar().getBodyStyle()));
    }

    @Test
    void everyRecommendationCarriesABreakdownMatchingItsPercentage() {
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(15000))
                .budgetMax(BigDecimal.valueOf(35000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        List<CarRecommendation> results = engine.recommend(prefs);

        assertFalse(results.isEmpty());
        for (CarRecommendation rec : results) {
            assertFalse(rec.getBreakdown().criteria().isEmpty());
            assertEquals(rec.getBreakdown().total(), rec.getMatchPercentage());
        }
    }

    @Test
    void everyRecommendationCarriesAnExplanation() {
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(15000))
                .budgetMax(BigDecimal.valueOf(35000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        List<CarRecommendation> results = engine.recommend(prefs);

        assertFalse(results.isEmpty());
        for (CarRecommendation rec : results) {
            assertTrue(rec.getExplanation() != null);
        }
        // The best match should have at least one thing going for it.
        assertFalse(results.get(0).getExplanation().strengths().isEmpty());
    }

    @Test
    void topRecommendationHasAllRequiredFields() {
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(15000))
                .budgetMax(BigDecimal.valueOf(35000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        CarRecommendation top = engine.recommend(prefs).get(0);

        assertEquals(1, top.getRank());
        assertTrue(top.getMatchPercentage() > 0);
        assertTrue(top.getCar().getMsrp().compareTo(BigDecimal.ZERO) > 0);
        assertTrue(top.getCar().getUsedMarketValue().compareTo(BigDecimal.ZERO) > 0);
        assertTrue(top.getCar().getHorsepower() > 0);
        assertTrue(top.getCar().getMpgAverage() > 0);
        assertTrue(top.getCar().getReliabilityScore().signum() > 0);
        assertTrue(top.getCar().getAftermarketSupport().signum() > 0);
    }
}
