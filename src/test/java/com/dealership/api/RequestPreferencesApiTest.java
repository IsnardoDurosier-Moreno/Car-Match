package com.dealership.api;

import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.repository.CarRepository;
import com.dealership.service.RecommendationEngine;
import com.dealership.service.RecommendationResult;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stage 6 item 4: every engine option reaches the engine under its own name. The engine is a mock, so each test
 * captures the UserPreferences the controller built (the ranking itself is tested in RecommendationControllerTest).
 */
@WebMvcTest(RecommendationController.class)
class RequestPreferencesApiTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private RecommendationEngine engine;

    @MockBean
    private CarRepository repository;

    private static final String ALL_FIELDS = """
            {"budgetMax": 40000, "requiredBudgetMin": 10000, "preferredBudgetMin": 20000,
             "vehicleTypes": ["SEDAN", "SUV"], "minPassengers": 5, "condition": "USED",
             "requiredDrivetrains": ["AWD"], "preferredDrivetrains": ["FOUR_WD"],
             "requiredTransmissions": ["AUTOMATIC"], "preferredTransmissions": ["DCT"],
             "requiredMinMpg": 20, "preferredMinMpg": 30,
             "requiredMinHorsepower": 150, "requiredMaxHorsepower": 400,
             "preferredMinHorsepower": 200, "preferredMaxHorsepower": 300,
             "primaryUseCase": "DAILY_DRIVING", "secondaryUseCases": ["TOWING"],
             "importance": {"PERFORMANCE": 8, "BUDGET": 10, "RELIABILITY": 0}}""";

    private ResultActions post(String json) throws Exception {
        return mockMvc.perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/recommendations")
                        .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private UserPreferences sent(String json) throws Exception {
        when(engine.recommendWithExclusions(any(UserPreferences.class)))
                .thenReturn(new RecommendationResult(List.of(), List.of()));
        post(json).andExpect(status().isOk());
        ArgumentCaptor<UserPreferences> captor = ArgumentCaptor.forClass(UserPreferences.class);
        verify(engine).recommendWithExclusions(captor.capture());
        return captor.getValue();
    }

    @Test
    void everyFieldReachesTheEngineUnderItsOwnName() throws Exception {
        UserPreferences p = sent(ALL_FIELDS);

        assertAll(
                () -> assertEquals(new BigDecimal("40000"), p.getBudgetMax()),
                () -> assertEquals(new BigDecimal("10000"), p.getRequiredBudgetMin()),
                () -> assertEquals(new BigDecimal("20000"), p.getPreferredBudgetMin()),
                () -> assertEquals(Set.of(BodyStyle.SEDAN, BodyStyle.SUV), p.getVehicleTypes()),
                () -> assertEquals(5, p.getMinPassengers()),
                () -> assertEquals(VehicleCondition.USED, p.getCondition()),
                () -> assertEquals(Set.of(Drivetrain.AWD), p.getRequiredDrivetrains()),
                () -> assertEquals(Set.of(Drivetrain.FOUR_WD), p.getPreferredDrivetrains()),
                () -> assertEquals(Set.of(Transmission.AUTOMATIC), p.getRequiredTransmissions()),
                () -> assertEquals(Set.of(Transmission.DCT), p.getPreferredTransmissions()),
                () -> assertEquals(20, p.getRequiredMinMpg()),
                () -> assertEquals(30, p.getPreferredMinMpg()),
                () -> assertEquals(150, p.getRequiredMinHorsepower()),
                () -> assertEquals(400, p.getRequiredMaxHorsepower()),
                () -> assertEquals(200, p.getPreferredMinHorsepower()),
                () -> assertEquals(300, p.getPreferredMaxHorsepower()),
                () -> assertEquals(VehicleUseCase.DAILY_DRIVING, p.getPrimaryUseCase()),
                () -> assertEquals(Set.of(VehicleUseCase.TOWING), p.getSecondaryUseCases()),
                () -> assertEquals(Map.of(Criterion.PERFORMANCE, 8, Criterion.BUDGET, 10, Criterion.RELIABILITY, 0),
                        p.getImportance()));
    }

    @Test
    void theBudgetMinimumIsOptional() throws Exception {
        UserPreferences p = sent("{\"budgetMax\": 40000, \"primaryUseCase\": \"DAILY_DRIVING\"}");

        assertAll(() -> assertNull(p.getPreferredBudgetMin()), () -> assertNull(p.getRequiredBudgetMin()),
                () -> assertEquals(Map.of(), p.getImportance(), "nothing rated: every criterion keeps its default"));
    }

    @Test
    void anOutOfRangeRatingIsReportedWithItsCriterion() throws Exception {
        post("{\"budgetMax\": 40000, \"primaryUseCase\": \"DAILY_DRIVING\", \"importance\": {\"PERFORMANCE\": 11}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid preferences"))
                .andExpect(jsonPath("$.violations[0].field").value("importance.PERFORMANCE"))
                .andExpect(jsonPath("$.violations[0].message").value("must be 0-10, was 11"));
        verifyNoInteractions(engine);
    }

    @Test
    void aMissingRatingIsRefused() throws Exception {
        post("{\"budgetMax\": 40000, \"primaryUseCase\": \"DAILY_DRIVING\", \"importance\": {\"PERFORMANCE\": null}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid request"))
                .andExpect(jsonPath("$.violations[0].field").value("importance[PERFORMANCE]"))
                .andExpect(jsonPath("$.violations[0].message").value("must not be null"));
        verifyNoInteractions(engine);
    }

    @Test
    void anUnknownCriterionListsTheAllowedOnes() throws Exception {
        post("{\"budgetMax\": 40000, \"primaryUseCase\": \"DAILY_DRIVING\", \"importance\": {\"COMFORT\": 5}}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Unreadable request"))
                .andExpect(jsonPath("$.violations[0].field").value("importance"))
                .andExpect(jsonPath("$.violations[0].message").value("\"COMFORT\" is not one of BUDGET, FUEL_ECONOMY, "
                        + "PERFORMANCE, DRIVETRAIN_TRANSMISSION, USE_CASE, RELIABILITY, AFTERMARKET"));
        verifyNoInteractions(engine);
    }

    @Test
    void anUnknownFieldIsRefusedNotIgnored() throws Exception {
        // The old name of requiredMinMpg: silently ignoring it would drop the user's requirement.
        post("{\"budgetMax\": 40000, \"primaryUseCase\": \"DAILY_DRIVING\", \"minMpg\": 30}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Unreadable request"))
                .andExpect(jsonPath("$.violations[0].field").value("minMpg"))
                .andExpect(jsonPath("$.violations[0].message").value("is not a field of this request (see API.md)"));
        verifyNoInteractions(engine);
    }
}
