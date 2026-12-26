package com.dealership.repository;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import com.dealership.config.DatabaseConfig;
import com.dealership.model.Car;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class JdbcCarRepositoryTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("car_dealership_test")
            .withUsername("test")
            .withPassword("test");

    private static DatabaseConfig databaseConfig;
    private static JdbcCarRepository repository;

    @BeforeAll
    static void setUp() throws SQLException, IOException {
        postgres.start();
        databaseConfig = new DatabaseConfig(new DatabaseConfig.DbSettings(
                postgres.getJdbcUrl(),
                postgres.getUsername(),
                postgres.getPassword()));

        try (Connection conn = databaseConfig.getDataSource().getConnection()) {
            TestDatabase.loadSchemaAndSeed(conn); // same loader as the local-PostgreSQL tests
        }

        repository = new JdbcCarRepository(databaseConfig.getDataSource());
    }

    @AfterAll
    static void tearDown() {
        if (databaseConfig != null) {
            databaseConfig.close();
        }
    }

    @Test
    void findAllReturnsSeededCars() {
        List<Car> cars = repository.findAll();
        assertFalse(cars.isEmpty());
    }

    @Test
    void findByIdReturnsExistingCar() {
        List<Car> cars = repository.findAll();
        Car first = cars.get(0);
        assertTrue(repository.findById(first.getId()).isPresent());
    }
}
