package com.dealership.api;

import com.dealership.preference.UserPreferences;
import com.dealership.repository.CarRepository;
import com.dealership.repository.RepositoryException;
import com.dealership.service.RecommendationEngine;
import com.dealership.service.RecommendationResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Every error path of the API and its status code, all in the ApiError format.
 * <p>
 * The engine and repository are Mockito mocks ({@code @MockBean}): a test programs them to throw, which is
 * how a database outage or a bug is simulated without breaking anything real. 400 cases never reach them,
 * because the request is rejected before the engine is called.
 */
@WebMvcTest(RecommendationController.class)
@ExtendWith(OutputCaptureExtension.class)
class ApiErrorHandlingTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private RecommendationEngine engine;

    @MockBean
    private CarRepository repository;

    /** A valid request; each test changes one or two fields. */
    private static Map<String, Object> validBody() {
        Map<String, Object> body = new HashMap<>();
        body.put("preferredBudgetMin", 20000);
        body.put("budgetMax", 40000);
        body.put("condition", "EITHER");
        body.put("primaryUseCase", "DAILY_DRIVING");
        return body;
    }

    private ResultActions postJson(String json) throws Exception {
        return mockMvc.perform(post("/api/recommendations").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions postBody(Map<String, Object> body) throws Exception {
        return postJson(objectMapper.writeValueAsString(body));
    }

    @Test
    void validRequestIsAccepted() throws Exception {
        when(engine.recommendWithExclusions(any(UserPreferences.class)))
                .thenReturn(new RecommendationResult(List.of(), List.of()));

        postBody(validBody()).andExpect(status().isOk());
    }

    // --- 400: business rules (InvalidPreferencesException) ---

    @Test
    void budgetMinAboveBudgetMaxIs400WithTheFieldName() throws Exception {
        Map<String, Object> body = validBody();
        body.put("preferredBudgetMin", 50000);
        body.put("budgetMax", 30000);

        postBody(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value("Invalid preferences"))
                .andExpect(jsonPath("$.message").value("The request has 1 problem."))
                .andExpect(jsonPath("$.violations[0].field").value("preferredBudgetMin"))
                .andExpect(jsonPath("$.violations[0].message").value("must be at most budgetMax (30000)"));
    }

    @Test
    void messagesNameTheFieldsTheClientSent() throws Exception {
        Map<String, Object> body = validBody();
        body.put("requiredMinHorsepower", 400);
        body.put("requiredMaxHorsepower", 200);

        postBody(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("requiredMinHorsepower"))
                .andExpect(jsonPath("$.violations[0].message").value("must be at most requiredMaxHorsepower (200)"));
    }

    @Test
    void everyProblemIsReportedAtOnce() throws Exception {
        Map<String, Object> body = validBody();
        body.put("minPassengers", 0);
        body.put("requiredMinMpg", -1);
        body.put("requiredMinHorsepower", 400);
        body.put("requiredMaxHorsepower", 200);

        postBody(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The request has 3 problems."))
                .andExpect(jsonPath("$.violations[0].field").value("minPassengers"))
                .andExpect(jsonPath("$.violations[1].field").value("requiredMinMpg"))
                .andExpect(jsonPath("$.violations[2].field").value("requiredMinHorsepower"));
    }

    // --- 400: shape (@Valid) ---

    @Test
    void missingRequiredFieldIs400InTheSameFormat() throws Exception {
        Map<String, Object> body = validBody();
        body.remove("budgetMax");

        postBody(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid request"))
                .andExpect(jsonPath("$.violations[0].field").value("budgetMax"))
                .andExpect(jsonPath("$.violations[0].message").value("must not be null"));
    }

    // --- 400: unreadable body ---

    @Test
    void unknownValueInAListNamesTheFieldAndTheAllowedValues() throws Exception {
        Map<String, Object> body = validBody();
        body.put("vehicleTypes", List.of("SEDNA"));

        postBody(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Unreadable request"))
                .andExpect(jsonPath("$.violations[0].field").value("vehicleTypes"))
                .andExpect(jsonPath("$.violations[0].message").value(startsWith("\"SEDNA\" is not one of SEDAN, ")));
    }

    @Test
    void unknownSingleValueNamesTheField() throws Exception {
        Map<String, Object> body = validBody();
        body.put("condition", "BRAND_NEW");

        postBody(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("condition"))
                .andExpect(jsonPath("$.violations[0].message").value("\"BRAND_NEW\" is not one of NEW, USED, EITHER"));
    }

    @Test
    void wrongTypeNamesTheField() throws Exception {
        Map<String, Object> body = validBody();
        body.put("budgetMax", "lots");

        postBody(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("budgetMax"))
                .andExpect(jsonPath("$.violations[0].message").value("has the wrong type"));
    }

    @Test
    void brokenJsonIs400WithoutViolations() throws Exception {
        postJson("{\"budgetMax\": 40000,")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The request body is not valid JSON."))
                .andExpect(jsonPath("$.violations").doesNotExist());
    }

    // --- 503: database down ---

    @Test
    void databaseDownIs503AndHidesTheCause(CapturedOutput log) throws Exception {
        when(engine.recommendWithExclusions(any(UserPreferences.class))).thenThrow(new RepositoryException(
                "Failed to find matching cars", new SQLException("connection refused: db-host:5432")));

        postBody(validBody())
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.message").value(GlobalExceptionHandler.UNAVAILABLE_MESSAGE))
                .andExpect(content().string(not(containsString("connection refused"))))
                .andExpect(content().string(not(containsString("db-host"))))
                .andExpect(content().string(not(containsString("Failed to find"))));

        // ...but the server log has the full story, cause included.
        assertTrue(log.getOut().contains("connection refused: db-host:5432"), "cause must be logged");
    }

    @Test
    void databaseDownOnCarDetailsIs503() throws Exception {
        when(repository.findById(anyString())).thenThrow(new RepositoryException("Failed to find car by id: c001",
                new SQLException("timeout")));

        mockMvc.perform(get("/api/cars/c001"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().string(not(containsString("timeout"))));
    }

    // --- 500: bugs ---

    @Test
    void unexpectedErrorIs500AndHidesTheMessage(CapturedOutput log) throws Exception {
        when(engine.recommendWithExclusions(any(UserPreferences.class)))
                .thenThrow(new IllegalStateException("secret internal detail"));

        postBody(validBody())
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("Internal error"))
                .andExpect(jsonPath("$.message").value(GlobalExceptionHandler.INTERNAL_MESSAGE))
                .andExpect(content().string(not(containsString("secret"))));

        assertTrue(log.getOut().contains("secret internal detail"), "the bug must be logged");
    }

    // --- Spring's own client errors keep their status (the catch-all must not turn them into 500) ---

    @Test
    void wrongMethodIs405() throws Exception {
        mockMvc.perform(get("/api/recommendations"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405));
    }

    @Test
    void wrongContentTypeIs415() throws Exception {
        mockMvc.perform(post("/api/recommendations").contentType(MediaType.TEXT_PLAIN).content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.status").value(415));
    }
}
