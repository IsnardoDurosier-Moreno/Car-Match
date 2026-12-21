package com.dealership.repository;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.stream.Stream;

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

        runSqlScripts(
                "src/main/resources/db/schema.sql",
                "src/main/resources/db/seed_makes.sql",
                "src/main/resources/db/seed_cars.sql");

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

    private static void runSqlScripts(String... paths) throws SQLException, IOException {
        try (Connection conn = databaseConfig.getDataSource().getConnection();
             Statement stmt = conn.createStatement()) {
            for (String path : paths) {
                String sql = Files.readString(Path.of(path), StandardCharsets.UTF_8);
                for (String statement : splitStatements(sql)) {
                    if (!statement.isBlank()) {
                        stmt.execute(statement);
                    }
                }
            }
        }
    }

    private static List<String> splitStatements(String sql) {
        return Stream.of(sql.split(";"))
                .map(String::trim)
                .filter(s -> !s.isEmpty() && !s.startsWith("--"))
                .toList();
    }
}
