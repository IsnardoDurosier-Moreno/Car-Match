package com.dealership.api;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.FuelEconomyProvenance;
import com.dealership.model.Powertrain;
import com.dealership.model.Transmission;
import com.dealership.repository.CarRepository;
import com.dealership.repository.ExcludedMakesCarRepository;
import com.dealership.repository.InMemoryCarRepository;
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
import java.util.Set;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Fuel economy in the API (V5): {@code mpgAverage} (what scoring and the filter use) apart from EPA's official
 * {@code mpgCombined}, where the figures come from, nulls for what is not assessed, and exclusions with a reason.
 */
@WebMvcTest(RecommendationController.class)
class FuelEconomyApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private static Car car(String id, String make, Integer city, Integer highway, Powertrain powertrain,
                           Integer official, FuelEconomyProvenance provenance) {
        return new Car(id, make, "Model " + id, "Base", 2022, BodyStyle.SEDAN, BigDecimal.valueOf(25000),
                BigDecimal.valueOf(20000), 200, city, highway, BigDecimal.valueOf(80),
                Drivetrain.FWD, 4, Transmission.CVT, BigDecimal.valueOf(50), false,
                400, 5, powertrain, official, provenance);
    }

    private static final List<Car> CARS = List.of(
            car("s1", "Honda", 30, 38, Powertrain.GASOLINE, 33, new FuelEconomyProvenance("FUELECONOMY_GOV_LIVE",
                    "AS_PUBLISHED", "PRELIMINARY", null, OffsetDateTime.parse("2026-12-28T12:00:00Z"), null)),
            car("u1", "Honda", null, null, null, null, null),
            car("t1", "Tesla", null, null, null, null, null));

    private ResultActions recommend(Integer minMpg) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("preferredBudgetMin", 0, "budgetMax", 50000,
                "primaryUseCase", "DAILY_DRIVING"));
        if (minMpg != null) {
            body.put("requiredMinMpg", minMpg);
        }
        return mockMvc.perform(post("/api/recommendations").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body))).andExpect(status().isOk());
    }

    @Test
    void aSourcedCarShowsItsAverageItsOfficialFigureAndWhereTheyCameFrom() throws Exception {
        recommend(25)
                .andExpect(jsonPath("$.recommendations", hasSize(1)))
                .andExpect(jsonPath("$.recommendations[0].car.id").value("s1"))
                .andExpect(jsonPath("$.recommendations[0].car.mpgAverage").value(34))
                .andExpect(jsonPath("$.recommendations[0].car.mpgCombined").value(33))
                .andExpect(jsonPath("$.recommendations[0].car.mpgSource").value("SOURCE_RECORD"))
                .andExpect(jsonPath("$.recommendations[0].car.powertrain").value("GASOLINE"))
                .andExpect(jsonPath("$.recommendations[0].car.fuelEconomySource.sourceKind")
                        .value("FUELECONOMY_GOV_LIVE"))
                .andExpect(jsonPath("$.recommendations[0].car.fuelEconomySource.yearStatus").value("PRELIMINARY"));
    }

    @Test
    void aRequiredMinimumReportsUnknownMpgAsAnExclusionButNeverAHiddenMake() throws Exception {
        recommend(25)
                .andExpect(jsonPath("$.exclusions", hasSize(1)))
                .andExpect(jsonPath("$.exclusions[0].carId").value("u1"))
                .andExpect(jsonPath("$.exclusions[0].requirement").value("requiredMinMpg"))
                .andExpect(jsonPath("$.exclusions[0].reason").value("FUEL_ECONOMY_NOT_VERIFIED"))
                .andExpect(jsonPath("$.exclusions[0].message").value(
                        "Excluded: You require at least 25 MPG, but this vehicle's verified gasoline MPG is unavailable."));
    }

    @Test
    void unknownMpgIsNullInJsonNeverZero() throws Exception {
        recommend(null)
                .andExpect(jsonPath("$.exclusions", hasSize(0)))
                .andExpect(jsonPath("$.recommendations[?(@.car.id == 'u1')].car.mpgAverage").value(contains(nullValue())))
                .andExpect(jsonPath("$.recommendations[?(@.car.id == 'u1')].car.mpgCombined").value(contains(nullValue())))
                .andExpect(jsonPath("$.recommendations[?(@.car.id == 'u1')].car.mpgSource").value(contains(nullValue())))
                .andExpect(jsonPath("$.recommendations[?(@.car.id == 'u1')].car.powertrain").value(contains(nullValue())))
                .andExpect(jsonPath("$.recommendations[?(@.car.id == 'u1')].car.fuelEconomySource")
                        .value(contains(nullValue())))
                .andExpect(jsonPath("$.recommendations[?(@.car.make == 'Tesla')]").isEmpty());
    }

    @TestConfiguration
    static class TestConfig {
        @Bean
        CarRepository carRepository() {
            return new ExcludedMakesCarRepository(new InMemoryCarRepository(CARS), Set.of("Tesla"));
        }

        @Bean
        RecommendationEngine recommendationEngine(CarRepository carRepository) {
            return new RecommendationEngine(carRepository);
        }
    }
}
