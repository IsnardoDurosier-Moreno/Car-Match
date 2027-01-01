package com.dealership.api;

import com.dealership.model.AftermarketBand;
import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.ReliabilityBand;
import com.dealership.model.ShopperAssessment;
import com.dealership.model.Transmission;
import com.dealership.repository.CarRepository;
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
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.nullValue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stage 6 item 6: shoppers get the band description and notes of the published assessments, never the reliability or
 * aftermarket number (owner, 2026-12-30: hidden in the API itself). The numbers still rank the cars. Made-up values.
 */
@WebMvcTest(RecommendationController.class)
class ShopperAssessmentApiTest {

    // Distinctive scores, so a leak of either one anywhere in the JSON is easy to find.
    private static final BigDecimal RELIABILITY = new BigDecimal("83.47");
    private static final BigDecimal AFTERMARKET = new BigDecimal("61.29");
    private static final BigDecimal LOW_RELIABILITY = new BigDecimal("47.13");

    private static final ShopperAssessment RELIABLE = ShopperAssessment.reliability(75,
            List.of("test: the water pump can fail early", "test: rust on the rear arches"));
    private static final ShopperAssessment PARTS = ShopperAssessment.aftermarket(60, List.of());

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    private static Car car(String id, BigDecimal reliability, BigDecimal aftermarket, ShopperAssessment r,
                           ShopperAssessment a) {
        return new Car(id, "Honda", "Model", "Base", 2022, BodyStyle.SEDAN, BigDecimal.valueOf(25000),
                BigDecimal.valueOf(20000), 200, 30, 38, reliability, Drivetrain.FWD, 4, Transmission.CVT, aftermarket,
                false, 400, 5, null, null, null, r, a);
    }

    private static final List<Car> CARS = List.of(
            car("p1", RELIABILITY, AFTERMARKET, RELIABLE, PARTS),          // both published
            car("p2", LOW_RELIABILITY, null, ShopperAssessment.reliability(40, List.of()), null),
            car("f1", new BigDecimal("72.5"), new BigDecimal("55.5"), null, null));   // fixture: scores, no bands

    private ResultActions recommend(Map<String, Object> extra) throws Exception {
        Map<String, Object> body = new java.util.HashMap<>(Map.of("budgetMax", 50000,
                "primaryUseCase", "DAILY_DRIVING"));
        body.putAll(extra);
        return mockMvc.perform(post("/api/recommendations").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body))).andExpect(status().isOk());
    }

    private static String car(String id) {
        return "$.recommendations[?(@.car.id == '" + id + "')].car.";
    }

    @Test
    void aPublishedAssessmentShowsItsBandDescriptionAndNotes() throws Exception {
        recommend(Map.of())
                .andExpect(jsonPath(car("p1") + "reliability.description")
                        .value(contains(ReliabilityBand.BAND_75.description())))
                .andExpect(jsonPath(car("p1") + "reliability.notes[*]").value(contains(
                        "test: the water pump can fail early", "test: rust on the rear arches")))
                .andExpect(jsonPath(car("p1") + "aftermarket.description")
                        .value(contains(AftermarketBand.BAND_60.description())));
    }

    @Test
    void noNotesIsAnEmptyList() throws Exception {
        // isArray: an empty list, never null (exists() and isEmpty() would both accept null).
        recommend(Map.of())
                .andExpect(jsonPath(car("p1") + "aftermarket.notes").value(contains(empty())))
                .andExpect(jsonPath(car("p2") + "reliability.notes").value(contains(empty())));
        mockMvc.perform(get("/api/cars/p2"))
                .andExpect(jsonPath("$.reliability.notes").isArray())
                .andExpect(jsonPath("$.reliability.notes").isEmpty());
    }

    @Test
    void withoutAPublishedAssessmentBothAreNullEvenWithFixtureScores() throws Exception {
        recommend(Map.of())
                .andExpect(jsonPath(car("f1") + "reliability").value(contains(nullValue())))
                .andExpect(jsonPath(car("f1") + "aftermarket").value(contains(nullValue())))
                .andExpect(jsonPath(car("p2") + "aftermarket").value(contains(nullValue())));
    }

    @Test
    void theNumbersAreNeverSentByEitherEndpoint() throws Exception {
        List<String> bodies = List.of(
                recommend(Map.of()).andReturn().getResponse().getContentAsString(),
                mockMvc.perform(get("/api/cars/p1")).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString());
        for (String json : bodies) {
            for (String leak : List.of("reliabilityScore", "aftermarketSupport", "83.47", "61.29", "47.13",
                    "72.5", "55.5", "\"band\"")) {
                assertFalse(json.contains(leak), () -> "'" + leak + "' in " + json);
            }
        }
    }

    @Test
    void oneCarShowsTheSameWordsAsInTheRecommendations() throws Exception {
        mockMvc.perform(get("/api/cars/p1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reliability.description").value(ReliabilityBand.BAND_75.description()))
                .andExpect(jsonPath("$.reliability.notes[0]").value("test: the water pump can fail early"))
                .andExpect(jsonPath("$.aftermarket.notes").isEmpty());
        mockMvc.perform(get("/api/cars/f1"))
                .andExpect(jsonPath("$.reliability").value(nullValue()))
                .andExpect(jsonPath("$.aftermarket").value(nullValue()));
    }

    @Test
    void theHiddenScoresStillRankTheCars() throws Exception {
        // Reliability is the only thing that matters here: 83.47 (p1), then 72.5 (f1), then 47.13 (p2).
        Map<String, Integer> onlyReliability = Map.of("BUDGET", 0, "FUEL_ECONOMY", 0, "PERFORMANCE", 0,
                "DRIVETRAIN_TRANSMISSION", 0, "USE_CASE", 0, "RELIABILITY", 10, "AFTERMARKET", 0);
        recommend(Map.of("importance", onlyReliability))
                .andExpect(jsonPath("$.recommendations[*].car.id").value(contains("p1", "f1", "p2")));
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
