package com.dealership.repository;

import com.dealership.config.DatabaseConfig;
import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.Criterion;
import com.dealership.preference.VehicleUseCase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * V8 (user data, Stage 7 item 2): every rule the database holds for users, preference profiles and saved vehicles.
 * One migrated database with the seed cars; each test runs in one transaction that is rolled back at the end, and
 * each statement expected to fail runs behind a savepoint, so the transaction goes on (ARCHITECTURE.md, transactions
 * walkthrough, section 3). Made-up people only.
 */
class UserDataSchemaTest {

    private static final String NAME = "car_dealership_user_schema_test";
    private static final String CHECK = "23514";
    private static final String UNIQUE = "23505";
    private static final String FOREIGN_KEY = "23503";
    private static final String NOT_NULL = "23502";

    /** A well-formed BCrypt hash (made up): $2a$, cost 10, 53 characters of salt and hash. */
    static final String HASH = "$2a$10$" + "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0";

    private static DataSource db;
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
        c.rollback();           // nothing a test wrote survives it
        c.close();
    }

    // --- helpers ---

    private void ok(String sql) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    private String value(String sql) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    /** The statement fails with {@code sqlState}; a savepoint keeps the rest of the test's transaction usable. */
    private SQLException refused(String sqlState, String sql) throws SQLException {
        Savepoint before = c.setSavepoint();
        SQLException e = assertThrows(SQLException.class, () -> ok(sql), sql);
        c.rollback(before);
        assertEquals(sqlState, e.getSQLState(), () -> sql + ": " + e.getMessage());
        return e;
    }

    private static String quote(String text) {
        return "'" + text.replace("'", "''") + "'";
    }

    private int user(String email) throws SQLException {
        return Integer.parseInt(value("INSERT INTO users (email, display_name, password_hash) VALUES ("
                + quote(email) + ", 'Test Person', " + quote(HASH) + ") RETURNING id"));
    }

    private String insertUser(String email, String displayName, String hash) {
        return "INSERT INTO users (email, display_name, password_hash) VALUES (" + quote(email) + ", "
                + quote(displayName) + ", " + quote(hash) + ")";
    }

    private int profile(int userId, String name) throws SQLException {
        return Integer.parseInt(value("INSERT INTO preference_profiles (user_id, name, budget_max, primary_use_case) "
                + "VALUES (" + userId + ", " + quote(name) + ", 30000, 'DAILY_DRIVING') RETURNING id"));
    }

    /** A profile INSERT for a new user with the given extra columns and values. */
    private String insertProfile(String columns, String values) throws SQLException {
        int userId = user("p" + System.nanoTime() + "@example.com");
        return "INSERT INTO preference_profiles (user_id, name, budget_max, primary_use_case" + columns + ") VALUES ("
                + userId + ", 'test', 30000, 'DAILY_DRIVING'" + values + ")";
    }

    private int configuration(String publicId) throws SQLException {
        return Integer.parseInt(value("SELECT id FROM configurations WHERE public_id = " + quote(publicId)));
    }

    // --- users ---

    @Test
    void aUserGetsARandomPublicIdAndACreationTime() throws Exception {
        int id = user("ann@example.com");
        assertEquals("uuid", value("SELECT pg_typeof(public_id)::text FROM users WHERE id = " + id));
        assertEquals("t", value("SELECT created_at = now() FROM users WHERE id = " + id));
        int other = user("bob@example.com");
        assertEquals("f", value("SELECT (SELECT public_id FROM users WHERE id = " + id + ") = "
                + "(SELECT public_id FROM users WHERE id = " + other + ")"));
    }

    @Test
    void anEmailIsUniqueIgnoringCaseAndKeptAsTyped() throws Exception {
        user("Ann@Example.com");
        refused(UNIQUE, insertUser("ann@example.com", "Ann", HASH));
        refused(UNIQUE, insertUser("ANN@EXAMPLE.COM", "Ann", HASH));
        assertEquals("Ann@Example.com", value("SELECT email FROM users"));
    }

    @Test
    void anEmailMustLookLikeOne() throws Exception {
        for (String bad : new String[] {"ann", "ann@example", "@example.com", "ann@", "ann smith@example.com",
                "ann@@example.com", " ann@example.com", "ann@example.com\n"}) {
            refused(CHECK, insertUser(bad, "Ann", HASH));
        }
        String local = "a".repeat(254 - "@example.com".length());
        ok(insertUser(local + "@example.com", "Ann", HASH));                 // 254 characters: the limit
        refused(CHECK, insertUser("a" + local + "@example.com", "Ann", HASH)); // 255
    }

    @Test
    void aDisplayNameIsOneTrimmedLineOfAtMost100Characters() throws Exception {
        for (String bad : new String[] {"", "   ", " Ann", "Ann ", "Ann\nSmith", "x".repeat(101)}) {
            refused(CHECK, insertUser("ann@example.com", bad, HASH));
        }
        ok(insertUser("ann@example.com", "x".repeat(100), HASH));
        refused(NOT_NULL, "INSERT INTO users (email, password_hash) VALUES ('bob@example.com', " + quote(HASH) + ")");
    }

    @Test
    void onlyABcryptHashIsStoredNeverAPassword() throws Exception {
        for (String bad : new String[] {"hunter2", "", HASH.replace("$2a$", "$2x$"), HASH.substring(1),
                HASH.substring(0, 59), HASH + "a", HASH.replace("$10$", "$1$"), HASH.substring(0, 59) + "!"}) {
            refused(CHECK, insertUser("ann" + bad.length() + "@example.com", "Ann", bad));
        }
        ok(insertUser("a@example.com", "Ann", HASH));
        ok(insertUser("b@example.com", "Ann", HASH.replace("$2a$", "$2b$")));
        ok(insertUser("c@example.com", "Ann", HASH.replace("$2a$", "$2y$")));
        refused(NOT_NULL, "INSERT INTO users (email, display_name) VALUES ('d@example.com', 'Ann')");
    }

    // --- preference profiles: single values ---

    @Test
    void aProfileNeedsOnlyItsUserNameBudgetAndUseCase() throws Exception {
        int id = profile(user("ann@example.com"), "Daily driver");
        assertEquals("1 EITHER 2 true true", value("SELECT version || ' ' || condition || ' ' || min_passengers || ' ' "
                + "|| (public_id IS NOT NULL) || ' ' || (created_at = updated_at) FROM preference_profiles "
                + "WHERE id = " + id));
        refused(NOT_NULL, insertProfile("", "").replace(", 30000", ", NULL"));
        refused(NOT_NULL, insertProfile("", "").replace("'DAILY_DRIVING'", "NULL"));
    }

    @Test
    void severalProfilesPerUserEachNameOncePerUserIgnoringCase() throws Exception {
        int ann = user("ann@example.com");
        int bob = user("bob@example.com");
        profile(ann, "Daily driver");
        profile(ann, "Weekend project");
        refused(UNIQUE, "INSERT INTO preference_profiles (user_id, name, budget_max, primary_use_case) VALUES ("
                + ann + ", 'daily DRIVER', 30000, 'DAILY_DRIVING')");
        profile(bob, "Daily driver");                                   // another user's names are separate
        assertEquals("3", value("SELECT count(*) FROM preference_profiles"));
    }

    @Test
    void aProfileNameIsOneTrimmedLineOfAtMost100Characters() throws Exception {
        int ann = user("ann@example.com");
        for (String bad : new String[] {"", " ", " Daily", "Daily ", "Daily\ndriver", "x".repeat(101)}) {
            refused(CHECK, "INSERT INTO preference_profiles (user_id, name, budget_max, primary_use_case) VALUES ("
                    + ann + ", " + quote(bad) + ", 30000, 'DAILY_DRIVING')");
        }
        profile(ann, "x".repeat(100));
    }

    @Test
    void budgetsArePositiveAndAMinimumIsAtMostTheMaximum() throws Exception {
        refused(CHECK, insertProfile("", "").replace(", 30000,", ", 0,"));
        refused(CHECK, insertProfile("", "").replace(", 30000,", ", -1,"));
        for (String column : new String[] {"required_budget_min", "preferred_budget_min"}) {
            refused(CHECK, insertProfile(", " + column, ", -0.01"));
            refused(CHECK, insertProfile(", " + column, ", 30000.01"));
            ok(insertProfile(", " + column, ", 0"));
            ok(insertProfile(", " + column, ", 30000"));                 // equal to the maximum
        }
    }

    @Test
    void passengersMpgAndHorsepowerArePositive() throws Exception {
        refused(CHECK, insertProfile(", min_passengers", ", 0"));
        ok(insertProfile(", min_passengers", ", 1"));
        for (String column : new String[] {"required_min_mpg", "preferred_min_mpg", "required_min_horsepower",
                "required_max_horsepower", "preferred_min_horsepower", "preferred_max_horsepower"}) {
            refused(CHECK, insertProfile(", " + column, ", 0"));
            ok(insertProfile(", " + column, ", 1"));
        }
    }

    @Test
    void aHorsepowerRangeNeedsItsMinimumAtMostItsMaximum() throws Exception {
        for (String range : new String[] {"required", "preferred"}) {
            String columns = ", " + range + "_min_horsepower, " + range + "_max_horsepower";
            refused(CHECK, insertProfile(columns, ", 301, 300"));
            ok(insertProfile(columns, ", 300, 300"));
            ok(insertProfile(columns, ", 150, 300"));
        }
    }

    @Test
    void aVersionStartsAt1AndNeverFallsBelow() throws Exception {
        refused(CHECK, insertProfile(", version", ", 0"));
        int id = profile(user("ann@example.com"), "Daily driver");
        refused(CHECK, "UPDATE preference_profiles SET version = 0 WHERE id = " + id);
    }

    @Test
    void everyChangeOfAProfileMovesItsUpdatedAt() throws Exception {
        int id = profile(user("ann@example.com"), "Daily driver");
        // Even a change that tries to set updated_at itself gets the time of the change.
        ok("UPDATE preference_profiles SET budget_max = 25000, updated_at = '2000-01-01' WHERE id = " + id);
        assertEquals("t", value("SELECT updated_at = now() FROM preference_profiles WHERE id = " + id));
    }

    // --- allowed values match the Java enums ---

    @Test
    void everyJavaEnumValueIsAcceptedAndATypoIsNot() throws Exception {
        for (VehicleCondition v : VehicleCondition.values()) {
            ok(insertProfile(", condition", ", '" + v + "'"));
        }
        refused(CHECK, insertProfile(", condition", ", 'ANY'"));
        for (VehicleUseCase v : VehicleUseCase.values()) {
            ok(insertProfile("", "").replace("'DAILY_DRIVING'", "'" + v + "'"));
        }
        refused(CHECK, insertProfile("", "").replace("'DAILY_DRIVING'", "'daily_driving'"));

        int p = profile(user("ann@example.com"), "Every value");
        for (BodyStyle v : BodyStyle.values()) {
            ok("INSERT INTO profile_vehicle_types VALUES (" + p + ", '" + v + "')");
        }
        refused(CHECK, "INSERT INTO profile_vehicle_types VALUES (" + p + ", 'SEDNA')");
        for (String kind : new String[] {"REQUIRED", "PREFERRED"}) {
            for (Drivetrain v : Drivetrain.values()) {
                ok("INSERT INTO profile_drivetrains VALUES (" + p + ", '" + kind + "', '" + v + "')");
            }
            for (Transmission v : Transmission.values()) {
                ok("INSERT INTO profile_transmissions VALUES (" + p + ", '" + kind + "', '" + v + "')");
            }
        }
        refused(CHECK, "INSERT INTO profile_drivetrains VALUES (" + p + ", 'REQUIRED', '4WD')");
        refused(CHECK, "INSERT INTO profile_drivetrains VALUES (" + p + ", 'MAYBE', 'FWD')");
        refused(CHECK, "INSERT INTO profile_transmissions VALUES (" + p + ", 'REQUIRED', 'AUTO')");
        refused(CHECK, "INSERT INTO profile_transmissions VALUES (" + p + ", 'MAYBE', 'CVT')");
        for (VehicleUseCase v : VehicleUseCase.values()) {
            ok("INSERT INTO profile_secondary_use_cases VALUES (" + p + ", '" + v + "')");
        }
        refused(CHECK, "INSERT INTO profile_secondary_use_cases VALUES (" + p + ", 'COMMUTING')");
        for (Criterion v : Criterion.values()) {
            ok("INSERT INTO profile_importance VALUES (" + p + ", '" + v + "', 5)");
        }
        refused(CHECK, "INSERT INTO profile_importance VALUES (" + p + ", 'COMFORT', 5)");
    }

    // --- preference profiles: sets and ratings ---

    @Test
    void aSetHoldsEachValueOnce() throws Exception {
        int p = profile(user("ann@example.com"), "Daily driver");
        ok("INSERT INTO profile_vehicle_types VALUES (" + p + ", 'SEDAN')");
        refused(UNIQUE, "INSERT INTO profile_vehicle_types VALUES (" + p + ", 'SEDAN')");
        ok("INSERT INTO profile_drivetrains VALUES (" + p + ", 'REQUIRED', 'AWD')");
        refused(UNIQUE, "INSERT INTO profile_drivetrains VALUES (" + p + ", 'REQUIRED', 'AWD')");
        ok("INSERT INTO profile_drivetrains VALUES (" + p + ", 'PREFERRED', 'AWD')");   // the other set
        ok("INSERT INTO profile_transmissions VALUES (" + p + ", 'PREFERRED', 'MANUAL')");
        refused(UNIQUE, "INSERT INTO profile_transmissions VALUES (" + p + ", 'PREFERRED', 'MANUAL')");
        ok("INSERT INTO profile_secondary_use_cases VALUES (" + p + ", 'TOWING')");
        refused(UNIQUE, "INSERT INTO profile_secondary_use_cases VALUES (" + p + ", 'TOWING')");
        ok("INSERT INTO profile_importance VALUES (" + p + ", 'BUDGET', 8)");
        refused(UNIQUE, "INSERT INTO profile_importance VALUES (" + p + ", 'BUDGET', 3)");
    }

    @Test
    void aRatingIs0To10() throws Exception {
        int p = profile(user("ann@example.com"), "Daily driver");
        refused(CHECK, "INSERT INTO profile_importance VALUES (" + p + ", 'BUDGET', -1)");
        refused(CHECK, "INSERT INTO profile_importance VALUES (" + p + ", 'BUDGET', 11)");
        refused(NOT_NULL, "INSERT INTO profile_importance VALUES (" + p + ", 'BUDGET', NULL)");
        ok("INSERT INTO profile_importance VALUES (" + p + ", 'BUDGET', 0)");
        ok("INSERT INTO profile_importance VALUES (" + p + ", 'USE_CASE', 10)");
    }

    @Test
    void childRowsNeedAnExistingProfile() throws Exception {
        refused(FOREIGN_KEY, "INSERT INTO profile_vehicle_types VALUES (-1, 'SEDAN')");
        refused(FOREIGN_KEY, "INSERT INTO profile_importance VALUES (-1, 'BUDGET', 5)");
        refused(FOREIGN_KEY, "INSERT INTO preference_profiles (user_id, name, budget_max, primary_use_case) "
                + "VALUES (-1, 'x', 1, 'RACE')");
    }

    @Test
    void rulesAcrossRowsAreJavasNotTheDatabases() throws Exception {
        // UserPreferences.build() refuses both; one row can't show either, so the database accepts them.
        int p = profile(user("ann@example.com"), "Daily driver");
        ok("INSERT INTO profile_secondary_use_cases VALUES (" + p + ", 'DAILY_DRIVING')");   // = the primary
        for (Criterion v : Criterion.values()) {
            ok("INSERT INTO profile_importance VALUES (" + p + ", '" + v + "', 0)");        // every rating 0
        }
    }

    // --- saved vehicles ---

    @Test
    void aUserSavesACarOnce() throws Exception {
        int ann = user("ann@example.com");
        int car = configuration("c001");
        ok("INSERT INTO saved_vehicles (user_id, configuration_id) VALUES (" + ann + ", " + car + ")");
        refused(UNIQUE, "INSERT INTO saved_vehicles (user_id, configuration_id) VALUES (" + ann + ", " + car + ")");
        ok("INSERT INTO saved_vehicles (user_id, configuration_id) VALUES (" + user("bob@example.com") + ", " + car
                + ")");
        refused(FOREIGN_KEY, "INSERT INTO saved_vehicles (user_id, configuration_id) VALUES (" + ann + ", -1)");
        refused(FOREIGN_KEY, "INSERT INTO saved_vehicles (user_id, configuration_id) VALUES (-1, " + car + ")");
        assertEquals("t", value("SELECT bool_and(saved_at = now()) FROM saved_vehicles"));
    }

    @Test
    void aSavedConfigurationCantBeDeletedFromTheCatalogue() throws Exception {
        int car = configuration("c001");
        ok("INSERT INTO saved_vehicles (user_id, configuration_id) VALUES (" + user("ann@example.com") + ", " + car
                + ")");
        // The catalogue's own rows go first, so the only thing left holding the configuration is the saved vehicle.
        ok("DELETE FROM pricing WHERE configuration_id = " + car);
        ok("DELETE FROM car_specs WHERE configuration_id = " + car);

        SQLException e = refused(FOREIGN_KEY, "DELETE FROM configurations WHERE id = " + car);
        assertTrue(e.getMessage().contains("saved_vehicles"), e.getMessage());

        ok("DELETE FROM saved_vehicles WHERE configuration_id = " + car);
        ok("DELETE FROM configurations WHERE id = " + car);                  // nobody has it saved any more
    }

    // --- deleting a user ---

    @Test
    void deletingAUserDeletesEverythingOfTheirsAndNothingElse() throws Exception {
        int ann = user("ann@example.com");
        int bob = user("bob@example.com");
        for (int who : new int[] {ann, bob}) {
            int p = profile(who, "Daily driver");
            ok("INSERT INTO profile_vehicle_types VALUES (" + p + ", 'SEDAN')");
            ok("INSERT INTO profile_drivetrains VALUES (" + p + ", 'REQUIRED', 'AWD')");
            ok("INSERT INTO profile_transmissions VALUES (" + p + ", 'PREFERRED', 'MANUAL')");
            ok("INSERT INTO profile_secondary_use_cases VALUES (" + p + ", 'TOWING')");
            ok("INSERT INTO profile_importance VALUES (" + p + ", 'BUDGET', 8)");
            ok("INSERT INTO saved_vehicles (user_id, configuration_id) VALUES (" + who + ", "
                    + configuration("c001") + ")");
        }
        String counts = "SELECT (SELECT count(*) FROM users) || ' ' || (SELECT count(*) FROM preference_profiles) "
                + "|| ' ' || (SELECT count(*) FROM profile_vehicle_types) || ' ' || "
                + "(SELECT count(*) FROM profile_drivetrains) || ' ' || (SELECT count(*) FROM profile_transmissions) "
                + "|| ' ' || (SELECT count(*) FROM profile_secondary_use_cases) || ' ' || "
                + "(SELECT count(*) FROM profile_importance) || ' ' || (SELECT count(*) FROM saved_vehicles)";
        assertEquals("2 2 2 2 2 2 2 2", value(counts));
        String catalogue = value("SELECT count(*) FROM configurations");

        ok("DELETE FROM users WHERE id = " + ann);

        assertEquals("1 1 1 1 1 1 1 1", value(counts), "Ann's rows are gone, Bob's stay");
        assertEquals(String.valueOf(bob), value("SELECT string_agg(DISTINCT user_id::text, ',') FROM saved_vehicles"));
        assertEquals(catalogue, value("SELECT count(*) FROM configurations"), "the catalogue is untouched");
    }

    // --- the application's role ---

    @Test
    void theAppRoleCanReadAndWriteUserData() throws Exception {
        ok(DatabaseConfig.SET_APPLICATION_ROLE);
        assertEquals("carmatch_app", value("SELECT current_user"));
        int ann = user("ann@example.com");                                   // INSERT, and the id sequence
        int p = profile(ann, "Daily driver");
        ok("INSERT INTO profile_vehicle_types VALUES (" + p + ", 'SEDAN')");
        ok("INSERT INTO profile_drivetrains VALUES (" + p + ", 'REQUIRED', 'AWD')");
        ok("INSERT INTO profile_transmissions VALUES (" + p + ", 'PREFERRED', 'MANUAL')");
        ok("INSERT INTO profile_secondary_use_cases VALUES (" + p + ", 'TOWING')");
        ok("INSERT INTO profile_importance VALUES (" + p + ", 'BUDGET', 8)");
        ok("INSERT INTO saved_vehicles (user_id, configuration_id) VALUES (" + ann + ", " + configuration("c001")
                + ")");
        ok("UPDATE preference_profiles SET budget_max = 1, version = version + 1 WHERE id = " + p);
        ok("UPDATE users SET display_name = 'Ann' WHERE id = " + ann);
        ok("DELETE FROM users WHERE id = " + ann);                           // and the cascades
        assertEquals("0", value("SELECT count(*) FROM preference_profiles"));
    }
}
