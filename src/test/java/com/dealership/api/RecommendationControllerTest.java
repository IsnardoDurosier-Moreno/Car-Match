package com.dealership.api;

import com.dealership.policy.DealershipPolicy;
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

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RecommendationController.class)
class RecommendationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void postRecommendationsReturnsRankedResults() throws Exception {
        Map<String, Object> body = Map.of(
                "budgetMin", 20000,
                "budgetMax", 40000,
                "vehicleTypes", Set.of("SEDAN", "SUV"),
                "minMpg", 25,
                "minPassengers", 4,
                "condition", "EITHER",
                "preferredDrivetrains", Set.of("FWD", "AWD"),
                "primaryUseCase", "DAILY_DRIVING");

        mockMvc.perform(post("/api/recommendations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recommendations").isArray())
                .andExpect(jsonPath("$.recommendations[0].rank").value(1))
                .andExpect(jsonPath("$.recommendations[0].matchPercentage").isNumber())
                .andExpect(jsonPath("$.recommendations[0].car.make").exists())
                .andExpect(jsonPath("$.recommendations[0].car.horsepower").isNumber())
                .andExpect(jsonPath("$.recommendations[0].car.reliabilityScore").isNumber());
    }

    @Test
    void postRecommendationsReturns400WhenInvalid() throws Exception {
        Map<String, Object> body = Map.of(
                "budgetMax", 40000,
                "primaryUseCase", "DAILY_DRIVING");

        mockMvc.perform(post("/api/recommendations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getCarReturns404ForTesla() throws Exception {
        // c039 is the Tesla Model 3 in the seed data; policy must hide it from the details endpoint too
        mockMvc.perform(get("/api/cars/c039"))
                .andExpect(status().isNotFound());
    }

    @Test
    void getCarReturnsAllowedCar() throws Exception {
        mockMvc.perform(get("/api/cars/c001"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.make").value("Honda"));
    }

    @Test
    void recommendationsNeverIncludeTesla() throws Exception {
        // Budget wide enough that the Tesla would qualify if the policy were missing
        Map<String, Object> body = Map.of(
                "budgetMin", 0,
                "budgetMax", 500000,
                "primaryUseCase", "DAILY_DRIVING");

        mockMvc.perform(post("/api/recommendations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recommendations[?(@.car.make == 'Tesla')]").isEmpty());
    }

    // Mirrors AppConfig's wiring (AppConfig itself is not loaded by @WebMvcTest).
    @TestConfiguration
    static class TestConfig {
        @Bean
        CarRepository carRepository() {
            return new ExcludedMakesCarRepository(new InMemoryCarRepository(), DealershipPolicy.EXCLUDED_MAKES);
        }

        @Bean
        RecommendationEngine recommendationEngine(CarRepository carRepository) {
            return new RecommendationEngine(carRepository);
        }
    }
}
