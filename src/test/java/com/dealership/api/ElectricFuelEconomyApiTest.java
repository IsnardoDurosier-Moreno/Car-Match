package com.dealership.api;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.FuelEconomyProvenance;
import com.dealership.model.Powertrain;
import com.dealership.model.Transmission;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.repository.CarRepository;
import com.dealership.repository.InMemoryCarRepository;
import com.dealership.scoring.CriterionScore;
import com.dealership.scoring.RecommendationScorer;
import com.dealership.scoring.ScoreBreakdown;
import com.dealership.service.RecommendationEngine;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BEV and PHEV cars in the API (V5, option A). A selected BEV or PHEV record is the source of the car's powertrain and
 * provenance, but neither car has gasoline MPG or an official combined MPG: a PHEV's gasoline-mode combined figure is
 * a separate measurement (fuel_economy_values), never {@code mpgCombined}. Their fuel efficiency is not assessed.
 */
@WebMvcTest(RecommendationController.class)
class ElectricFuelEconomyApiTest {

    private static final FuelEconomyProvenance BEV_SOURCE = new FuelEconomyProvenance("FUELECONOMY_GOV_ARCHIVED",
            "AS_PUBLISHED", "FINAL", null, OffsetDateTime.parse("2026-12-20T12:00:00Z"),
            OffsetDateTime.parse("2026-11-20T08:00:00Z"));
    private static final FuelEconomyProvenance PHEV_SOURCE = new FuelEconomyProvenance("FUELECONOMY_GOV_LIVE",
            "AS_PUBLISHED", "PRELIMINARY", null, OffsetDateTime.parse("2026-12-28T12:00:00Z"), null);

    private static Car car(String id, Powertrain powertrain, FuelEconomyProvenance provenance) {
        return new Car(id, "Make", "Model " + id, "Base", 2024, BodyStyle.SEDAN, BigDecimal.valueOf(25000),
                BigDecimal.valueOf(20000), 200, null, null, BigDecimal.valueOf(80),
                Drivetrain.FWD, 0, Transmission.AUTOMATIC, BigDecimal.valueOf(50), false,
                400, 5, powertrain, null, provenance);
    }

    private static final Car BEV = car("bev1", Powertrain.BEV, BEV_SOURCE);
    private static final Car PHEV = car("phev1", Powertrain.PHEV, PHEV_SOURCE);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private ResultActions recommend(Integer minMpg) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("preferredBudgetMin", 0, "budgetMax", 50000,
                "primaryUseCase", "DAILY_DRIVING"));
        if (minMpg != null) {
            body.put("requiredMinMpg", minMpg);
        }
        return mockMvc.perform(post("/api/recommendations").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body))).andExpect(status().isOk());
    }

    /** The same preferences the controller builds from {@link #recommend}'s body without a minimum MPG. */
    private static UserPreferences prefs() {
        return UserPreferences.builder().preferredBudgetMin(BigDecimal.ZERO).budgetMax(BigDecimal.valueOf(50000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING).build();
    }

    @Test
    void neitherShowsGasolineMpgNorAnOfficialCombinedFigure() throws Exception {
        for (String id : List.of("bev1", "phev1")) {
            String car = "$.recommendations[?(@.car.id == '" + id + "')].car";
            recommend(null)
                    .andExpect(jsonPath(car + ".mpgAverage").value(contains(nullValue())))
                    .andExpect(jsonPath(car + ".mpgCombined").value(contains(nullValue())))
                    .andExpect(jsonPath(car + ".mpgSource").value(contains(nullValue())));
        }
    }

    @Test
    void theirPowertrainAndProvenanceAreShown() throws Exception {
        mockMvc.perform(get("/api/cars/bev1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.powertrain").value("BEV"))
                .andExpect(jsonPath("$.mpgCombined").value(nullValue()))
                .andExpect(jsonPath("$.fuelEconomySource.sourceKind").value("FUELECONOMY_GOV_ARCHIVED"))
                .andExpect(jsonPath("$.fuelEconomySource.valueKind").value("AS_PUBLISHED"))
                .andExpect(jsonPath("$.fuelEconomySource.yearStatus").value("FINAL"))
                .andExpect(jsonPath("$.fuelEconomySource.retrievedAt").exists())
                .andExpect(jsonPath("$.fuelEconomySource.snapshotAt").exists());
        mockMvc.perform(get("/api/cars/phev1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.powertrain").value("PHEV"))
                .andExpect(jsonPath("$.mpgCombined").value(nullValue()))
                .andExpect(jsonPath("$.mpgAverage").value(nullValue()))
                .andExpect(jsonPath("$.fuelEconomySource.sourceKind").value("FUELECONOMY_GOV_LIVE"))
                .andExpect(jsonPath("$.fuelEconomySource.yearStatus").value("PRELIMINARY"))
                .andExpect(jsonPath("$.fuelEconomySource.snapshotAt").value(nullValue()));
    }

    /**
     * Option A: recommended, with fuel efficiency not assessed (no demonstrated points, never 0) and coverage below
     * 100. The API's match percentage is the scorer's demonstrated total for exactly that breakdown.
     */
    @Test
    void theirFuelEfficiencyIsNotAssessedButTheyAreStillRecommended() throws Exception {
        RecommendationScorer scorer = new RecommendationScorer();
        for (Car car : List.of(BEV, PHEV)) {
            ScoreBreakdown breakdown = scorer.scoreWithBreakdown(car, prefs());
            CriterionScore fuel = breakdown.get(Criterion.FUEL_ECONOMY).orElseThrow();
            assertEquals(CriterionScore.Assessment.NOT_ASSESSED, fuel.assessment(), car.getId());
            assertEquals(0.0, fuel.contribution(), car.getId());
            assertTrue(breakdown.coverage() < 100.0, car.getId());
            recommend(null).andExpect(jsonPath("$.recommendations[?(@.car.id == '" + car.getId()
                    + "')].matchPercentage").value(contains(breakdown.total())));
        }
    }

    /** With a minimum MPG, neither qualifies: each is excluded with the reason, never compared using MPGe. */
    @Test
    void aMinimumMpgExcludesThemWithTheReason() throws Exception {
        recommend(25)
                .andExpect(jsonPath("$.recommendations", hasSize(0)))
                .andExpect(jsonPath("$.exclusions", hasSize(2)))
                .andExpect(jsonPath("$.exclusions[*].carId").value(containsInAnyOrder("bev1", "phev1")))
                .andExpect(jsonPath("$.exclusions[*].reason").value(containsInAnyOrder(
                        "FUEL_ECONOMY_NOT_VERIFIED", "FUEL_ECONOMY_NOT_VERIFIED")));
    }

    @TestConfiguration
    static class TestConfig {
        @Bean
        CarRepository carRepository() {
            return new InMemoryCarRepository(List.of(BEV, PHEV));
        }

        @Bean
        RecommendationEngine recommendationEngine(CarRepository carRepository) {
            return new RecommendationEngine(carRepository);
        }
    }
}
