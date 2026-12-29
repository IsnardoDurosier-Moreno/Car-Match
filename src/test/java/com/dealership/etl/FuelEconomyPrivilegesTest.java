package com.dealership.etl;

import com.dealership.config.DatabaseConfig;
import com.dealership.repository.JdbcCarRepository;
import com.dealership.repository.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static com.dealership.etl.EtlTestData.CIVIC;
import static com.dealership.etl.EtlTestData.cars;
import static com.dealership.etl.EtlTestData.query;
import static com.dealership.etl.FuelEconomyFixtures.FE_GOV;
import static com.dealership.etl.FuelEconomyFixtures.SPORT;
import static com.dealership.etl.FuelEconomyFixtures.claim;
import static com.dealership.etl.FuelEconomyFixtures.config;
import static com.dealership.etl.FuelEconomyFixtures.gasolineRecord;
import static com.dealership.etl.FuelEconomyFixtures.published;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Requirement A (2026-12-29): the application's role, carmatch_app, has no write privilege on fuel_economy_events, so
 * a direct write is refused by PostgreSQL's privileges, not only by the pg_trigger_depth() check. Events still appear,
 * written by the SECURITY DEFINER trigger functions, when the application role runs the workflow.
 */
class FuelEconomyPrivilegesTest {

    private DataSource db;

    @BeforeEach
    void setUp() throws Exception {
        db = EtlTestData.freshDatabase();
        new CatalogueLoader(db).load(cars(CIVIC));
        claim(db, SPORT, "GASOLINE");
    }

    /** Runs the statements as carmatch_app in one transaction; returns the first value of the last result. */
    private String asApplication(String... statements) throws SQLException {
        try (Connection c = db.getConnection()) {
            c.setAutoCommit(false);
            try (Statement stmt = c.createStatement()) {
                stmt.execute(DatabaseConfig.SET_APPLICATION_ROLE);
                String last = null;
                for (String sql : statements) {
                    if (stmt.execute(sql)) {
                        try (ResultSet rs = stmt.getResultSet()) {
                            last = rs.next() ? rs.getString(1) : null;
                        }
                    }
                }
                c.commit();
                return last;
            } catch (SQLException e) {
                c.rollback();
                throw e;
            }
        }
    }

    private void refusedAsApplication(String expected, String... statements) {
        SQLException e = assertThrows(SQLException.class, () -> asApplication(statements));
        assertTrue(e.getMessage().contains(expected), () -> "expected '" + expected + "' in: " + e.getMessage());
    }

    @Test
    void theApplicationRoleCantWriteTheHistoryDirectly() throws Exception {
        int record = gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33);
        FuelEconomyFixtures.approvedMapping(db, SPORT, record);
        String denied = "permission denied for table fuel_economy_events";
        refusedAsApplication(denied, FuelEconomyFixtures.OWNER,
                "INSERT INTO fuel_economy_events (event, actor_name, actor_role) VALUES ('SELECTED', 'x', 'OWNER')");
        refusedAsApplication(denied, "UPDATE fuel_economy_events SET note = 'changed'");
        refusedAsApplication(denied, "DELETE FROM fuel_economy_events");
        refusedAsApplication(denied, "TRUNCATE fuel_economy_events");
        assertEquals("3", asApplication("SELECT count(*) FROM fuel_economy_events"), "it can read the history");
    }

    /** The depth check is not the only protection: without it, the privileges still refuse. */
    @Test
    void privilegesRefuseEvenWithoutTheTriggerDepthCheck() throws Exception {
        EtlTestData.execute(db, "ALTER TABLE fuel_economy_events DISABLE TRIGGER fuel_economy_events_by_trigger_only");
        refusedAsApplication("permission denied for table fuel_economy_events", FuelEconomyFixtures.OWNER,
                "INSERT INTO fuel_economy_events (event, actor_name, actor_role) VALUES ('SELECTED', 'x', 'OWNER')");
    }

    @Test
    void theApplicationRoleCantChangeTheCatalogueKindOrTheMigrationHistory() {
        refusedAsApplication("permission denied for table catalogue_info", "DELETE FROM catalogue_info");
        refusedAsApplication("permission denied for table flyway_schema_history",
                "DELETE FROM flyway_schema_history");
    }

    @Test
    void theApplicationRoleRunsTheWholeWorkflowAndEventsAreStillRecorded() throws Exception {
        int record = gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33);
        int mapping = Integer.parseInt(asApplication(FuelEconomyFixtures.RESEARCHER,
                FuelEconomyFixtures.proposal(SPORT, record)));
        asApplication(FuelEconomyFixtures.OWNER, "SELECT approve_fuel_economy_mapping(" + mapping + ", 'test: ok')",
                "SELECT select_fuel_economy_mapping(" + mapping + ")");
        assertEquals("30/38 " + mapping, published(db, SPORT));
        asApplication(FuelEconomyFixtures.OWNER, "SELECT suspend_fuel_economy('MAPPING', " + mapping
                + ", 'RELIABILITY_CONCERN', 'test')");
        assertEquals("CLAIM_SET MAPPING_PROPOSED MAPPING_APPROVED SELECTED SUSPENDED SELECTION_CLEARED",
                query(db, "SELECT string_agg(event, ' ' ORDER BY id) FROM fuel_economy_events"));
        assertEquals("-/- none", published(db, SPORT));
        assertEquals("1", query(db, "SELECT count(*) FROM fuel_economy_events WHERE configuration_id = "
                + config(SPORT) + " AND event = 'SELECTED' AND mpg_city = 30"));
    }

    /** The application's own pool (DatabaseConfig) runs as carmatch_app and reads the catalogue. */
    @Test
    void theApplicationPoolRunsAsTheApplicationRole() throws Exception {
        DatabaseConfig config = new DatabaseConfig(new DatabaseConfig.DbSettings(
                TestDatabase.urlOf("car_dealership_etl_test"), TestDatabase.user(), TestDatabase.password()), true);
        try (Connection c = config.getDataSource().getConnection(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT current_user")) {
            rs.next();
            assertEquals("carmatch_app", rs.getString(1));
            assertEquals(1, new JdbcCarRepository(config.getDataSource()).findAll().size());
        } finally {
            config.close();
        }
    }
}
