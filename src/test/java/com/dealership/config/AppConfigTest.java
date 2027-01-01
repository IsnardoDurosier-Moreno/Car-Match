package com.dealership.config;

import com.dealership.repository.CarRepository;
import com.dealership.repository.TestDatabase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The real AppConfig, loaded by Spring (the API tests are @WebMvcTest slices that supply their own beans, so without
 * this nothing checks AppConfig's wiring). In-memory mode is the whole app through MockMvc; the JDBC cases load
 * AppConfig alone with an ApplicationContextRunner.
 */
@SpringBootTest(properties = "dealership.repository.type=inmemory")
@AutoConfigureMockMvc
class AppConfigTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void theRealWiringAppliesTheDealershipPolicy() throws Exception {
        mockMvc.perform(get("/api/cars/c039")).andExpect(status().isNotFound());   // the Tesla: excluded make
        mockMvc.perform(get("/api/cars/c001")).andExpect(status().isOk())
                .andExpect(jsonPath("$.make").value("Honda"));
    }

    @Test
    void theWholeAppAnswersARecommendation() throws Exception {
        mockMvc.perform(post("/api/recommendations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"preferredBudgetMin\": 0, \"budgetMax\": 500000, \"primaryUseCase\": \"DAILY_DRIVING\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recommendations[0].rank").value(1))
                .andExpect(jsonPath("$.recommendations[?(@.car.make == 'Tesla')]").isEmpty());
    }

    private static ApplicationContextRunner jdbc(String... properties) {
        return new ApplicationContextRunner().withUserConfiguration(AppConfig.class)
                .withPropertyValues("dealership.repository.type=jdbc").withPropertyValues(properties);
    }

    @Test
    void jdbcModeRefusesToStartWithoutAPassword() {
        for (String password : new String[] {"spring.datasource.password=", "spring.datasource.password=  "}) {
            jdbc(password).run(context -> {
                Throwable failure = context.getStartupFailure();
                assertTrue(failure != null, "start-up must fail");
                Throwable cause = failure;
                while (cause.getCause() != null) {
                    cause = cause.getCause();
                }
                assertEquals("DB_PASSWORD is not set; the app needs it to connect to the database "
                        + "(REPOSITORY_TYPE=jdbc)", cause.getMessage());
            });
        }
    }

    @Test
    void jdbcModeWithAPasswordReadsTheDatabaseThroughThePolicy() throws Exception {
        String skip = TestDatabase.skipReason();
        assumeTrue(skip == null, () -> skip);

        jdbc("spring.datasource.url=" + TestDatabase.urlOf("car_dealership_test"),
                "spring.datasource.username=" + TestDatabase.user(),
                "spring.datasource.password=" + TestDatabase.password())
                .run(context -> {
                    assertEquals(null, context.getStartupFailure());
                    CarRepository repository = context.getBean(CarRepository.class);
                    assertTrue(repository.findById("c001").isPresent(), "a fixture car from PostgreSQL");
                    assertFalse(repository.findById("c039").isPresent(), "the Tesla stays hidden");
                });
    }
}
