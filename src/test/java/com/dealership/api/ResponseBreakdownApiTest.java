package com.dealership.api;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.repository.CarRepository;
import com.dealership.repository.InMemoryCarRepository;
import com.dealership.service.RecommendationEngine;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stage 6 item 5: each recommendation carries its potential match, coverage and per-criterion breakdown, and the
 * breakdown never carries the reliability or aftermarket number (item 6). Made-up values.
 */
@WebMvcTest(RecommendationController.class)
class ResponseBreakdownApiTest {

    // Distinctive scores, so a leak anywhere in the JSON is easy to find.
    private static final String RELIABILITY = "83.47";
    private static final String AFTERMARKET = "61.29";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private static Car car(String id, BigDecimal reliability, BigDecimal aftermarket) {
        return new Car(id, "Honda", "Model", "Base", 2022, BodyStyle.SEDAN, BigDecimal.valueOf(25000),
                BigDecimal.valueOf(20000), 200, 30, 38, reliability, Drivetrain.FWD, 4, Transmission.CVT, aftermarket,
                false, 400, 5);
    }

    private static final List<Car> CARS = List.of(
            car("done", new BigDecimal(RELIABILITY), new BigDecimal(AFTERMARKET)),   // everything assessed
            car("open", null, null));                                                // neither reviewed score

    private JsonNode recommend(Map<String, Object> extra) throws Exception {
        Map<String, Object> body = new HashMap<>(Map.of("budgetMax", 50000, "primaryUseCase", "DAILY_DRIVING"));
        body.putAll(extra);
        String json = mockMvc.perform(post("/api/recommendations").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(json);
    }

    private static JsonNode item(JsonNode response, String id) {
        for (JsonNode item : response.get("recommendations")) {
            if (item.get("car").get("id").asText().equals(id)) {
                return item;
            }
        }
        throw new AssertionError("no recommendation for " + id);
    }

    private static JsonNode row(JsonNode item, String criterion) {
        for (JsonNode row : item.get("breakdown")) {
            if (row.get("criterion").asText().equals(criterion)) {
                return row;
            }
        }
        throw new AssertionError("no breakdown row for " + criterion);
    }

    private static List<String> criteria(JsonNode item) {
        List<String> names = new ArrayList<>();
        item.get("breakdown").forEach(row -> names.add(row.get("criterion").asText()));
        return names;
    }

    @Test
    void theRowsAreTheScoredCriteriaInOrder() throws Exception {
        JsonNode item = item(recommend(Map.of()), "done");
        // No preferred drivetrain/transmission and PERFORMANCE not rated: those two can't tell cars apart.
        assertEquals(List.of("BUDGET", "FUEL_ECONOMY", "USE_CASE", "RELIABILITY", "AFTERMARKET"), criteria(item));

        JsonNode withPreferences = item(recommend(Map.of("preferredDrivetrains", Set.of("FWD"),
                "importance", Map.of("PERFORMANCE", 3))), "done");
        assertEquals(List.of("BUDGET", "FUEL_ECONOMY", "PERFORMANCE", "DRIVETRAIN_TRANSMISSION", "USE_CASE",
                "RELIABILITY", "AFTERMARKET"), criteria(withPreferences));
    }

    @Test
    void importanceIsTheUsersRatingOrTheDefaultAndTheWeightsAddUpToOne() throws Exception {
        JsonNode item = item(recommend(Map.of("importance", Map.of("BUDGET", 3, "USE_CASE", 0))), "done");

        assertEquals(3, row(item, "BUDGET").get("importance").asInt());
        assertEquals(6, row(item, "FUEL_ECONOMY").get("importance").asInt(), "the default");
        assertEquals(0, row(item, "USE_CASE").get("importance").asInt(), "rated 0: kept, with weight 0");
        assertEquals(0.0, row(item, "USE_CASE").get("weight").asDouble());
        // 3 + 6 + 0 + 4 + 2 = 15: BUDGET weighs 3/15.
        assertEquals(0.2, row(item, "BUDGET").get("weight").asDouble());
        double sum = 0;
        for (JsonNode row : item.get("breakdown")) {
            sum += row.get("weight").asDouble();
        }
        assertEquals(1.0, sum, 0.003);
    }

    @Test
    void aFullyAssessedCarHasCoverage100AndItsPotentialIsItsMatch() throws Exception {
        JsonNode item = item(recommend(Map.of()), "done");

        assertEquals(100.0, item.get("coverage").asDouble());
        assertEquals(item.get("matchPercentage").asDouble(), item.get("potentialMatch").asDouble());
        item.get("breakdown").forEach(row -> assertEquals("ASSESSED", row.get("assessment").asText()));
    }

    @Test
    void missingReviewedScoresLowerTheCoverageAndRaiseThePotential() throws Exception {
        JsonNode item = item(recommend(Map.of()), "open");

        // Default weights without PERFORMANCE and DRIVETRAIN_TRANSMISSION: 8, 6, 10, 4, 2 of 30, so RELIABILITY and
        // AFTERMARKET weigh 6/30 = 20%, all of it missing.
        assertEquals(80.0, item.get("coverage").asDouble());
        assertEquals(item.get("matchPercentage").asDouble() + 20.0, item.get("potentialMatch").asDouble(), 0.05);
        assertEquals("NOT_ASSESSED", row(item, "RELIABILITY").get("assessment").asText());
        assertEquals("NOT_ASSESSED", row(item, "AFTERMARKET").get("assessment").asText());
    }

    @Test
    void thePointsAddUpToTheMatch() throws Exception {
        for (String id : List.of("done", "open")) {
            JsonNode item = item(recommend(Map.of()), id);
            double shown = 0;
            double shownPotential = 0;
            double hiddenWeight = 0;
            for (JsonNode row : item.get("breakdown")) {
                if (row.get("points").isNull()) {
                    hiddenWeight += row.get("weight").asDouble();
                } else {
                    shown += row.get("points").asDouble();
                    shownPotential += row.get("potentialPoints").asDouble();
                }
            }
            double match = item.get("matchPercentage").asDouble();
            if (id.equals("open")) {
                // Nothing reviewed is assessed: the shown rows are the whole match, and the hidden rows' best case
                // is 100 x their weight.
                assertEquals(match, shown, 0.05 * item.get("breakdown").size(), id);
                assertEquals(item.get("potentialMatch").asDouble(), shownPotential + 100 * hiddenWeight, 0.3, id);
            } else {
                assertTrue(shown < match, "the reviewed rows' points are in the match but not shown");
            }
        }
    }

    @Test
    void theReviewedRowsNeverCarryANumber() throws Exception {
        JsonNode response = recommend(Map.of());
        for (String id : List.of("done", "open")) {
            for (String criterion : List.of("RELIABILITY", "AFTERMARKET")) {
                JsonNode row = row(item(response, id), criterion);
                assertTrue(row.get("subScore").isNull(), id + " " + criterion);
                assertTrue(row.get("points").isNull(), id + " " + criterion);
                assertTrue(row.get("potentialPoints").isNull(), id + " " + criterion);
            }
        }
        String json = objectMapper.writeValueAsString(response);
        assertFalse(json.contains(RELIABILITY), json);
        assertFalse(json.contains(AFTERMARKET), json);
    }

    @Test
    void anAssessedRowHasItsSubScoreAndAMissingOneNever() throws Exception {
        JsonNode done = item(recommend(Map.of()), "done");
        JsonNode budget = row(done, "BUDGET");
        assertTrue(budget.get("subScore").isNumber());
        assertEquals(budget.get("subScore").asDouble() * budget.get("weight").asDouble(),
                budget.get("points").asDouble(), 0.1);
        assertEquals(budget.get("points").asDouble(), budget.get("potentialPoints").asDouble());

        // PROJECT averages aftermarket support into USE_CASE: without it the row is only partly assessed, so it has
        // points (the known part) and a higher best case, but no sub-score.
        JsonNode useCase = row(item(recommend(Map.of("primaryUseCase", "PROJECT")), "open"), "USE_CASE");
        assertEquals("PARTLY_ASSESSED", useCase.get("assessment").asText());
        assertTrue(useCase.get("subScore").isNull());
        assertTrue(useCase.get("potentialPoints").asDouble() > useCase.get("points").asDouble());
    }

    @TestConfiguration
    static class TestConfig {
        @Bean
        CarRepository carRepository() {
            return new InMemoryCarRepository(CARS);
        }

        @Bean
        RecommendationEngine recommendationEngine(CarRepository carRepository) {
            return new RecommendationEngine(carRepository);
        }
    }
}
