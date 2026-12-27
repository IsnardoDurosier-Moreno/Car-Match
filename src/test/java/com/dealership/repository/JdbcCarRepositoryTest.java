package com.dealership.repository;

import com.dealership.model.Car;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * JdbcCarRepository against the throwaway {@link TestDatabase} on local PostgreSQL (no Docker needed).
 * Skipped when no PostgreSQL is reachable.
 */
class JdbcCarRepositoryTest {

    private JdbcCarRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        String skipReason = TestDatabase.skipReason();
        assumeTrue(skipReason == null, () -> skipReason);
        repository = new JdbcCarRepository(TestDatabase.dataSource());
    }

    @Test
    void findAllReturnsTheWholeCatalogueOrderedById() {
        List<String> ids = repository.findAll().stream().map(Car::getId).toList();

        assertEquals(44, ids.size());
        assertEquals("c001", ids.get(0));
        assertEquals("c044", ids.get(43));
        assertEquals(ids.stream().sorted().toList(), ids);
    }

    @Test
    void idsMatchTheInMemoryRepository() {
        List<String> inMemory = new InMemoryCarRepository().findAll().stream().map(Car::getId).toList();
        List<String> database = repository.findAll().stream().map(Car::getId).toList();

        assertEquals(inMemory, database); // same ids, same order
    }

    @Test
    void findByPublicIdReturnsThatCar() {
        Car civic = repository.findById("c001").orElseThrow();

        assertEquals("Honda", civic.getMake());
        assertEquals("Civic", civic.getModel());
        assertEquals("Sport", civic.getTrim());
        assertEquals(2024, civic.getYear());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "c999",               // well-formed but unknown
            "17",                 // an old-style internal number: no longer an id
            "C001",               // ids are case-sensitive
            "",                   // blank
            "   ",
            "x' OR '1'='1",       // SQL injection attempt: must match nothing
            "c001'; DROP TABLE trims; --"
    })
    void unknownOrMalformedIdsAreNotFoundAndNeverThrow(String id) throws Exception {
        assertTrue(repository.findById(id).isEmpty(), "expected no car for id: " + id);
        assertEquals(44, countTrims(), "tables must be untouched");
    }

    @Test
    void nullIdIsNotFound() {
        assertTrue(repository.findById(null).isEmpty());
    }

    private static int countTrims() throws Exception {
        try (Connection c = TestDatabase.connect();
             Statement stmt = c.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT count(*) FROM trims")) {
            rs.next();
            return rs.getInt(1);
        }
    }
}
