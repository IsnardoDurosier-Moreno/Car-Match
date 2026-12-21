package com.dealership.api;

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

    @TestConfiguration
    static class TestConfig {
        @Bean
        RecommendationEngine recommendationEngine() {
            return new RecommendationEngine(new InMemoryCarRepository());
        }

        @Bean
        InMemoryCarRepository carRepository() {
            return new InMemoryCarRepository();
        }
    }
}
