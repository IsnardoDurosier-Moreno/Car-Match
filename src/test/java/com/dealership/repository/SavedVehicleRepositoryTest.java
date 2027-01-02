package com.dealership.repository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

import static com.dealership.repository.UserDataFixtures.HASH;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * {@link SavedVehicleRepository}, on the seed cars. Each test runs in one transaction that is rolled back at the end.
 * Made-up people only.
 */
class SavedVehicleRepositoryTest {

    private static final String NAME = "car_dealership_saved_vehicle_repository_test";
    private static DataSource db;
    private final UserRepository users = new UserRepository();
    private final SavedVehicleRepository saved = new SavedVehicleRepository();
    private Connection c;

    @BeforeAll
    static void createDatabase() throws Exception {
        String skip = TestDatabase.skipReason();
        assumeTrue(skip == null, () -> skip);
        db = TestDatabase.freshDatabase(NAME);
        try (Connection seed = db.getConnection()) {
            TestDatabase.loadSeed(seed);
        }
    }

    @BeforeEach
    void begin() throws SQLException {
        c = db.getConnection();
        c.setAutoCommit(false);
    }

    @AfterEach
    void rollBack() throws SQLException {
        c.rollback();
        c.close();
    }

    private UUID user(String email) throws SQLException {
        return users.create(c, email, "Test Person", HASH).publicId();
    }

    private static List<String> carIds(List<SavedVehicle> vehicles) {
        return vehicles.stream().map(SavedVehicle::carId).toList();
    }

    @Test
    void aSavedCarIsListed() throws Exception {
        UUID ann = user("ann@example.com");
        assertEquals(SaveResult.SAVED, saved.save(c, ann, "c001"));
        assertEquals(List.of("c001"), carIds(saved.list(c, ann)));
    }

    @Test
    void savingACarAgainChangesNothingAndIsReportedAsAlreadySaved() throws Exception {
        UUID ann = user("ann@example.com");
        saved.save(c, ann, "c001");
        SavedVehicle first = saved.list(c, ann).get(0);
        assertEquals(SaveResult.ALREADY_SAVED, saved.save(c, ann, "c001"));
        assertEquals(List.of(first), saved.list(c, ann));       // one row, the first saved time kept
    }

    @Test
    void savedCarsAreListedOldestFirst() throws Exception {
        UUID ann = user("ann@example.com");
        saved.save(c, ann, "c003");
        try (Statement s = c.createStatement()) {
            // now() is the transaction's start time; move the first save back so the order is by time, not id.
            s.execute("UPDATE saved_vehicles SET saved_at = saved_at - interval '1 day'");
        }
        saved.save(c, ann, "c001");
        assertEquals(List.of("c003", "c001"), carIds(saved.list(c, ann)));
    }

    @Test
    void removingASavedCarTakesItOffTheList() throws Exception {
        UUID ann = user("ann@example.com");
        saved.save(c, ann, "c001");
        saved.save(c, ann, "c002");
        assertTrue(saved.remove(c, ann, "c001"));
        assertEquals(List.of("c002"), carIds(saved.list(c, ann)));
        assertFalse(saved.remove(c, ann, "c001"), "already removed");
        assertFalse(saved.remove(c, ann, "no-such-car"));
    }

    @Test
    void eachUserSeesAndRemovesOnlyTheirOwnCars() throws Exception {
        UUID ann = user("ann@example.com");
        UUID bob = user("bob@example.com");
        saved.save(c, ann, "c001");
        saved.save(c, bob, "c002");
        assertEquals(List.of("c001"), carIds(saved.list(c, ann)));
        assertEquals(List.of("c002"), carIds(saved.list(c, bob)));
        assertFalse(saved.remove(c, bob, "c001"), "Bob can't remove Ann's car");
        assertEquals(List.of("c001"), carIds(saved.list(c, ann)));
    }

    @Test
    void twoUsersCanSaveTheSameCar() throws Exception {
        UUID ann = user("ann@example.com");
        UUID bob = user("bob@example.com");
        assertEquals(SaveResult.SAVED, saved.save(c, ann, "c001"));
        assertEquals(SaveResult.SAVED, saved.save(c, bob, "c001"));
    }

    @Test
    void anUnknownCarIsRefused() throws Exception {
        UUID ann = user("ann@example.com");
        assertThrows(UnknownCarException.class, () -> saved.save(c, ann, "no-such-car"));
        assertTrue(saved.list(c, ann).isEmpty());
    }

    @Test
    void anUnknownUserIsRefusedAndHasNoCars() throws Exception {
        UUID nobody = UUID.randomUUID();
        assertThrows(UnknownUserException.class, () -> saved.save(c, nobody, "c001"));
        assertTrue(saved.list(c, nobody).isEmpty());
    }
}
