package com.dealership.repository;

import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static com.dealership.repository.UserDataFixtures.HASH;
import static com.dealership.repository.UserDataFixtures.assertSamePreferences;
import static com.dealership.repository.UserDataFixtures.everyField;
import static com.dealership.repository.UserDataFixtures.failingOn;
import static com.dealership.repository.UserDataFixtures.minimal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * {@link ProfileRepository}. Most tests run in one transaction that is rolled back at the end. The tests of the
 * item's promise, "a failure halfway leaves nothing stored", commit through {@link Transactions} (each with a user
 * of its own) and then look from a separate connection. Made-up people only.
 */
class ProfileRepositoryTest {

    private static final String NAME = "car_dealership_profile_repository_test";
    private static DataSource db;
    private final UserRepository users = new UserRepository();
    private final ProfileRepository profiles = new ProfileRepository();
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

    private UUID user(Connection conn, String email) throws SQLException {
        return users.create(conn, email, "Test Person", HASH).publicId();
    }

    private static long count(Connection conn, String sql) throws SQLException {
        try (Statement s = conn.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        }
    }

    /** Rows in every child table for one profile. */
    private static long childRows(Connection conn, UUID profile) throws SQLException {
        return childRows(conn, count(conn, "SELECT id FROM preference_profiles WHERE public_id = '" + profile + "'"));
    }

    /** By internal id, so it still counts after the profile row is gone. */
    private static long childRows(Connection conn, long id) throws SQLException {
        long rows = 0;
        for (String table : List.of("profile_vehicle_types", "profile_drivetrains", "profile_transmissions",
                "profile_secondary_use_cases", "profile_importance")) {
            rows += count(conn, "SELECT count(*) FROM " + table + " WHERE profile_id = " + id);
        }
        return rows;
    }

    // --- round trips ---

    @Test
    void everyValueAndEverySetComesBackAsSaved() throws Exception {
        UUID ann = user(c, "ann@example.com");
        StoredProfile created = profiles.create(c, ann, "Weekend car", everyField());
        StoredProfile found = profiles.find(c, ann, created.publicId()).orElseThrow();
        assertEquals("Weekend car", found.name());
        assertEquals(1, found.version());
        assertSamePreferences(everyField(), found.preferences());
    }

    @Test
    void requiredAndPreferredChoicesStayApart() throws Exception {
        UUID ann = user(c, "ann@example.com");
        UserPreferences read = profiles.find(c, ann, profiles.create(c, ann, "p", everyField()).publicId())
                .orElseThrow().preferences();
        assertEquals(Set.of(Drivetrain.FWD, Drivetrain.AWD), read.getRequiredDrivetrains());
        assertEquals(Set.of(Drivetrain.AWD), read.getPreferredDrivetrains());
        assertEquals(everyField().getRequiredTransmissions(), read.getRequiredTransmissions());
        assertEquals(everyField().getPreferredTransmissions(), read.getPreferredTransmissions());
    }

    @Test
    void aMinimalProfileComesBackWithNoChoicesAndNoRatings() throws Exception {
        UUID ann = user(c, "ann@example.com");
        StoredProfile created = profiles.create(c, ann, "Just a budget", minimal());
        assertEquals(0, childRows(c, created.publicId()), "an empty set is stored as no rows");
        UserPreferences read = profiles.find(c, ann, created.publicId()).orElseThrow().preferences();
        assertSamePreferences(minimal(), read);
        assertTrue(read.getImportance().isEmpty(), "an unrated criterion stays unrated (its default applies)");
    }

    @Test
    void onlyTheRatingsGivenAreStoredAnExplicitZeroIncluded() throws Exception {
        UUID ann = user(c, "ann@example.com");
        UserPreferences read = profiles.find(c, ann, profiles.create(c, ann, "p", everyField()).publicId())
                .orElseThrow().preferences();
        assertEquals(Map.of(Criterion.BUDGET, 8, Criterion.PERFORMANCE, 6, Criterion.AFTERMARKET, 0),
                read.getImportance());
    }

    // --- update, list, delete ---

    @Test
    void anUpdateReplacesTheValuesAndChildRowsAndRaisesTheVersion() throws Exception {
        UUID ann = user(c, "ann@example.com");
        StoredProfile created = profiles.create(c, ann, "Weekend car", everyField());
        UserPreferences changed = UserPreferences.builder()
                .budgetMax(new BigDecimal("60000"))
                .vehicleTypes(Set.of(BodyStyle.COUPE))
                .primaryUseCase(VehicleUseCase.TRACK)
                .importance(Criterion.PERFORMANCE, 10)
                .build();
        StoredProfile updated = profiles.update(c, ann, created.publicId(), "Track car", changed).orElseThrow();
        assertEquals(2, updated.version());
        assertEquals(created.publicId(), updated.publicId());

        StoredProfile found = profiles.find(c, ann, created.publicId()).orElseThrow();
        assertEquals("Track car", found.name());
        assertEquals(2, found.version());
        assertSamePreferences(changed, found.preferences());
        assertEquals(2, childRows(c, created.publicId()), "the old child rows are gone: one type, one rating");
    }

    @Test
    void theListShowsTheUsersProfilesByNameIgnoringCase() throws Exception {
        UUID ann = user(c, "ann@example.com");
        profiles.create(c, ann, "weekend", minimal());
        profiles.create(c, ann, "Commute", minimal());
        profiles.create(c, ann, "Family", minimal());
        UUID bob = user(c, "bob@example.com");
        profiles.create(c, bob, "Bob's", minimal());
        assertEquals(List.of("Commute", "Family", "weekend"),
                profiles.list(c, ann).stream().map(ProfileSummary::name).toList());
    }

    @Test
    void deletingAProfileTakesItsChildRowsWithIt() throws Exception {
        UUID ann = user(c, "ann@example.com");
        StoredProfile created = profiles.create(c, ann, "Weekend car", everyField());
        long id = count(c, "SELECT id FROM preference_profiles WHERE public_id = '" + created.publicId() + "'");
        assertTrue(childRows(c, id) > 0);
        assertTrue(profiles.delete(c, ann, created.publicId()));
        assertTrue(profiles.find(c, ann, created.publicId()).isEmpty());
        assertEquals(0, childRows(c, id));
        assertFalse(profiles.delete(c, ann, created.publicId()), "already deleted");
    }

    // --- names ---

    @Test
    void aNameTheUserAlreadyHasIgnoringCaseIsRefused() throws Exception {
        UUID ann = user(c, "ann@example.com");
        profiles.create(c, ann, "Weekend car", minimal());
        Savepoint before = c.setSavepoint();
        ProfileNameTakenException e = assertThrows(ProfileNameTakenException.class,
                () -> profiles.create(c, ann, "WEEKEND CAR", minimal()));
        c.rollback(before);
        assertTrue(e.getMessage().contains("WEEKEND CAR"), e.getMessage());
        assertEquals(1, profiles.list(c, ann).size());
    }

    @Test
    void renamingOntoAnotherOfTheUsersProfilesIsRefused() throws Exception {
        UUID ann = user(c, "ann@example.com");
        profiles.create(c, ann, "Weekend car", minimal());
        StoredProfile commute = profiles.create(c, ann, "Commute", minimal());
        Savepoint before = c.setSavepoint();
        assertThrows(ProfileNameTakenException.class,
                () -> profiles.update(c, ann, commute.publicId(), "weekend car", minimal()));
        c.rollback(before);
        assertEquals("Commute", profiles.find(c, ann, commute.publicId()).orElseThrow().name());
    }

    @Test
    void twoUsersMayUseTheSameName() throws Exception {
        UUID ann = user(c, "ann@example.com");
        UUID bob = user(c, "bob@example.com");
        profiles.create(c, ann, "Weekend car", minimal());
        profiles.create(c, bob, "Weekend car", minimal());
        assertEquals(1, profiles.list(c, ann).size());
        assertEquals(1, profiles.list(c, bob).size());
    }

    // --- whose profile ---

    @Test
    void anotherUsersProfileCanNeitherBeReadNorChangedNorDeleted() throws Exception {
        UUID ann = user(c, "ann@example.com");
        UUID bob = user(c, "bob@example.com");
        StoredProfile annsProfile = profiles.create(c, ann, "Weekend car", everyField());

        assertTrue(profiles.find(c, bob, annsProfile.publicId()).isEmpty());
        assertTrue(profiles.update(c, bob, annsProfile.publicId(), "Mine now", minimal()).isEmpty());
        assertFalse(profiles.delete(c, bob, annsProfile.publicId()));
        assertTrue(profiles.list(c, bob).isEmpty());

        StoredProfile unchanged = profiles.find(c, ann, annsProfile.publicId()).orElseThrow();
        assertEquals("Weekend car", unchanged.name());
        assertEquals(1, unchanged.version());
        assertSamePreferences(everyField(), unchanged.preferences());
    }

    @Test
    void aProfileForAnUnknownUserIsRefused() throws Exception {
        UUID nobody = UUID.randomUUID();
        assertThrows(UnknownUserException.class, () -> profiles.create(c, nobody, "p", minimal()));
        assertTrue(profiles.find(c, nobody, UUID.randomUUID()).isEmpty());
        assertTrue(profiles.update(c, nobody, UUID.randomUUID(), "p", minimal()).isEmpty());
    }

    // --- the core's rules on read ---

    @Test
    void aStoredProfileTheCoresRulesRefuseIsReportedNotRepaired() throws Exception {
        UUID ann = user(c, "ann@example.com");
        StoredProfile created = profiles.create(c, ann, "p", minimal());
        try (Statement s = c.createStatement()) {
            // Written around the app: every criterion that counts rated 0. Each row is valid; the set isn't.
            s.execute("INSERT INTO profile_importance (profile_id, criterion, rating) "
                    + "SELECT id, unnest(ARRAY['BUDGET', 'FUEL_ECONOMY', 'USE_CASE', 'RELIABILITY', 'AFTERMARKET']), 0 "
                    + "FROM preference_profiles WHERE public_id = '" + created.publicId() + "'");
        }
        RepositoryException e = assertThrows(RepositoryException.class,
                () -> profiles.find(c, ann, created.publicId()));
        assertTrue(e.getMessage().contains(created.publicId().toString()), e.getMessage());
    }

    // --- one transaction: a failure halfway leaves nothing stored ---

    @Test
    void aCreateThatFailsHalfwayLeavesNoProfile() throws Exception {
        UUID ann = new Transactions(db).inTransaction(conn -> user(conn, "half-create@example.com"));
        // The row and the first child rows are written; the importance ratings' insert fails.
        Transactions failing = new Transactions(failingOn(db, "INSERT INTO profile_importance"));
        long before = allProfileRows();
        assertThrows(RepositoryException.class,
                () -> failing.inTransaction(conn -> profiles.create(conn, ann, "Weekend car", everyField())));

        try (Connection look = db.getConnection()) {
            assertTrue(profiles.list(look, ann).isEmpty());
        }
        assertEquals(before, allProfileRows(), "not one row of the profile or its children was kept");
    }

    /** Committed rows in the profile table and every child table, seen from a separate connection. */
    private static long allProfileRows() throws SQLException {
        try (Connection look = db.getConnection()) {
            long rows = 0;
            for (String table : List.of("preference_profiles", "profile_vehicle_types", "profile_drivetrains",
                    "profile_transmissions", "profile_secondary_use_cases", "profile_importance")) {
                rows += count(look, "SELECT count(*) FROM " + table);
            }
            return rows;
        }
    }

    @Test
    void anUpdateThatFailsHalfwayLeavesTheProfileAsItWas() throws Exception {
        Transactions transactions = new Transactions(db);
        UUID ann = transactions.inTransaction(conn -> user(conn, "half-update@example.com"));
        StoredProfile before = transactions.inTransaction(conn -> profiles.create(conn, ann, "Weekend car",
                everyField()));

        // The row is updated and the old child rows deleted; inserting the new ratings fails.
        UserPreferences changed = UserPreferences.builder()
                .budgetMax(new BigDecimal("60000"))
                .primaryUseCase(VehicleUseCase.TRACK)
                .importance(Criterion.PERFORMANCE, 10)
                .build();
        Transactions failing = new Transactions(failingOn(db, "INSERT INTO profile_importance"));
        assertThrows(RepositoryException.class, () -> failing.inTransaction(conn ->
                profiles.update(conn, ann, before.publicId(), "Renamed", changed)));

        try (Connection look = db.getConnection()) {
            StoredProfile after = profiles.find(look, ann, before.publicId()).orElseThrow();
            assertEquals("Weekend car", after.name());
            assertEquals(1, after.version());
            assertSamePreferences(everyField(), after.preferences());
        }
    }

    @Test
    void aRefusalLaterInTheSameTransactionUndoesTheSavedProfile() throws Exception {
        Transactions transactions = new Transactions(db);
        UUID ann = transactions.inTransaction(conn -> user(conn, "later-refusal@example.com"));
        // A use case of two steps (what a service does): the profile is stored, then the second step is refused.
        assertThrows(UnknownCarException.class, () -> transactions.inTransaction(conn -> {
            profiles.create(conn, ann, "Weekend car", everyField());
            return saved.save(conn, ann, "no-such-car");
        }));
        try (Connection look = db.getConnection()) {
            assertTrue(profiles.list(look, ann).isEmpty());
        }
    }

    // --- the application role ---

    @Test
    void everyRepositoryWorksAsTheApplicationRole() throws Exception {
        try (Statement s = c.createStatement()) {
            s.execute("SET LOCAL ROLE carmatch_app");       // until this test's rollback
        }
        UUID ann = user(c, "ann@example.com");
        StoredProfile created = profiles.create(c, ann, "Weekend car", everyField());
        profiles.update(c, ann, created.publicId(), "Weekend car", minimal()).orElseThrow();
        assertEquals(SaveResult.SAVED, saved.save(c, ann, "c001"));
        assertEquals(1, saved.list(c, ann).size());
        assertTrue(profiles.delete(c, ann, created.publicId()));
        assertInstanceOf(User.class, users.findByEmail(c, "ann@example.com").orElseThrow());
    }
}
