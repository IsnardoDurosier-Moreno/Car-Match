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
                "preferredBudgetMin", 20000,
                "budgetMax", 40000,
                "vehicleTypes", Set.of("SEDAN", "SUV"),
                "requiredMinMpg", 25,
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
                .andExpect(jsonPath("$.recommendations[0].car.reliabilityScore").doesNotExist())
                // The demo fixtures have scores but no published assessments (Stage 6 item 6).
                .andExpect(jsonPath("$.recommendations[0].car.reliability").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void postRecommendationsReturns400WhenInvalid() throws Exception {
        Map<String, Object> body = Map.of("budgetMax", 40000);   // primaryUseCase is required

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
                "preferredBudgetMin", 0,
                "budgetMax", 500000,
                "primaryUseCase", "DAILY_DRIVING");

        mockMvc.perform(post("/api/recommendations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recommendations[?(@.car.make == 'Tesla')]").isEmpty());
    }

    private com.fasterxml.jackson.databind.JsonNode recommend(Map<String, Object> body) throws Exception {
        String json = mockMvc.perform(post("/api/recommendations").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json).get("recommendations");
    }

    private static java.util.List<String> field(com.fasterxml.jackson.databind.JsonNode recs, String name) {
        java.util.List<String> values = new java.util.ArrayList<>();
        recs.forEach(r -> values.add(r.get("car").get(name).asText()));
        return values;
    }

    @Test
    void aRequiredDrivetrainFiltersAndAPreferredOneOnlyRanks() throws Exception {
        Map<String, Object> base = Map.of("budgetMax", 500000, "primaryUseCase", "DAILY_DRIVING");
        java.util.List<String> none = field(recommend(base), "id");
        Map<String, Object> required = new java.util.HashMap<>(base);
        required.put("requiredDrivetrains", Set.of("AWD"));
        Map<String, Object> preferred = new java.util.HashMap<>(base);
        preferred.put("preferredDrivetrains", Set.of("AWD"));
        java.util.List<String> requiredDrivetrains = field(recommend(required), "drivetrain");
        java.util.List<String> preferredIds = field(recommend(preferred), "id");

        org.junit.jupiter.api.Assertions.assertAll(
                () -> org.junit.jupiter.api.Assertions.assertFalse(requiredDrivetrains.isEmpty()),
                () -> org.junit.jupiter.api.Assertions.assertTrue(requiredDrivetrains.stream().allMatch("AWD"::equals),
                        "required: only AWD cars, got " + requiredDrivetrains),
                () -> org.junit.jupiter.api.Assertions.assertTrue(requiredDrivetrains.size() < none.size(),
                        "required: other cars are filtered out"),
                () -> org.junit.jupiter.api.Assertions.assertEquals(new java.util.HashSet<>(none),
                        new java.util.HashSet<>(preferredIds), "preferred: the same cars"),
                () -> org.junit.jupiter.api.Assertions.assertNotEquals(none, preferredIds,
                        "preferred: in a different order"));
    }

    @Test
    void importanceChangesTheRanking() throws Exception {
        java.util.List<String> byPerformance = field(recommend(Map.of("budgetMax", 500000,
                "primaryUseCase", "DAILY_DRIVING", "importance", Map.of("PERFORMANCE", 10, "BUDGET", 0))), "id");
        java.util.List<String> byBudget = field(recommend(Map.of("budgetMax", 500000,
                "primaryUseCase", "DAILY_DRIVING", "importance", Map.of("PERFORMANCE", 0, "BUDGET", 10))), "id");

        org.junit.jupiter.api.Assertions.assertEquals(new java.util.HashSet<>(byPerformance),
                new java.util.HashSet<>(byBudget), "importance never filters");
        org.junit.jupiter.api.Assertions.assertNotEquals(byPerformance, byBudget, "but it changes the order");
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
