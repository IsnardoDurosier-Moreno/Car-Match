package com.dealership.etl;

import com.dealership.repository.JdbcCarRepository;
import com.dealership.repository.RepositoryException;
import com.dealership.repository.TestDatabase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.SQLException;

import static com.dealership.etl.AssessmentFixtures.transaction;
import static com.dealership.etl.EtlTestData.CIVIC;
import static com.dealership.etl.EtlTestData.CIVIC_HATCH;
import static com.dealership.etl.EtlTestData.cars;
import static com.dealership.etl.EtlTestData.execute;
import static com.dealership.etl.EtlTestData.query;
import static com.dealership.etl.FuelEconomyFixtures.FE_GOV;
import static com.dealership.etl.FuelEconomyFixtures.OWNER;
import static com.dealership.etl.FuelEconomyFixtures.RESEARCHER;
import static com.dealership.etl.FuelEconomyFixtures.SPORT;
import static com.dealership.etl.FuelEconomyFixtures.TRENDS;
import static com.dealership.etl.FuelEconomyFixtures.approve;
import static com.dealership.etl.FuelEconomyFixtures.approvedMapping;
import static com.dealership.etl.FuelEconomyFixtures.claim;
import static com.dealership.etl.FuelEconomyFixtures.config;
import static com.dealership.etl.FuelEconomyFixtures.gasolineMpg;
import static com.dealership.etl.FuelEconomyFixtures.gasolineRecord;
import static com.dealership.etl.FuelEconomyFixtures.problems;
import static com.dealership.etl.FuelEconomyFixtures.propose;
import static com.dealership.etl.FuelEconomyFixtures.proposal;
import static com.dealership.etl.FuelEconomyFixtures.published;
import static com.dealership.etl.FuelEconomyFixtures.record;
import static com.dealership.etl.FuelEconomyFixtures.select;
import static com.dealership.etl.FuelEconomyFixtures.source;
import static com.dealership.etl.FuelEconomyFixtures.value;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fuel-economy provenance (V5), enforced by PostgreSQL: permanent source data, the powertrain claim, the mapping
 * lifecycle and who may act, the facts a mapping is checked against, selection, the Trends fallback, suspensions and
 * the REAL catalogue's refusal of development-only data. Every write is plain SQL, as psql would send it, so the
 * rules hold whoever writes. Made-up values only: none of this is EPA data.
 */
class FuelEconomyRulesTest {

    private static final String HATCH = "t-civic-hatch-2024";

    private DataSource db;

    @BeforeEach
    void setUp() throws Exception {
        db = EtlTestData.freshDatabase();
        new CatalogueLoader(db).load(cars(CIVIC, CIVIC_HATCH));
        claim(db, SPORT, "GASOLINE");
    }

    private SQLException refused(String expected, String... statements) {
        return refusedIn(db, expected, statements);
    }

    private static SQLException refusedIn(DataSource target, String expected, String... statements) {
        SQLException e = assertThrows(SQLException.class, () -> transaction(target, statements));
        assertTrue(e.getMessage().contains(expected), () -> "expected '" + expected + "' in: " + e.getMessage());
        return e;
    }

    private String events() throws Exception {
        return query(db, "SELECT string_agg(event || ' ' || actor_role || coalesce(' ' || mpg_city || '/' "
                + "|| mpg_highway, ''), '; ' ORDER BY id) FROM fuel_economy_events WHERE event <> 'CLAIM_SET'");
    }

    private String lastSuspension() throws Exception {
        return query(db, "SELECT max(id) FROM fuel_economy_suspensions");
    }

    // --- Sources, records and values ---

    @Test
    void sourcesAreDevelopmentOnly() {
        refused("fuel_economy_sources_approved_use_check",
                "INSERT INTO fuel_economy_sources (source_kind, original_url, retrieved_at, sha256, size_bytes, "
                        + "approved_use, limitations, notes) VALUES ('EPA_TRENDS', 'https://example.org', now(), "
                        + "md5('a') || md5('b'), 1, 'PRODUCTION', 'test', 'test')");
    }

    @Test
    void sourceDataIsNeverChangedOrDeleted() throws Exception {
        int record = gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33);
        for (String sql : new String[] {
                "UPDATE fuel_economy_sources SET notes = 'changed'",
                "DELETE FROM fuel_economy_sources",
                "UPDATE fuel_economy_source_years SET year_status = 'PRELIMINARY'",
                "UPDATE fuel_economy_records SET powertrain = 'BEV' WHERE id = " + record,
                "DELETE FROM fuel_economy_records",
                "UPDATE fuel_economy_values SET value = 31",
                "DELETE FROM fuel_economy_values"}) {
            refused("fuel-economy source data and history are kept", sql);
        }
        for (String table : new String[] {"fuel_economy_sources", "fuel_economy_source_years",
                "fuel_economy_records", "fuel_economy_values", "fuel_economy_mappings", "fuel_economy_suspensions",
                "fuel_economy_events"}) {
            refused("TRUNCATE on " + table + " refused", "TRUNCATE " + table + " CASCADE");
        }
        assertEquals("30.38.33", query(db, "SELECT string_agg(value::text, '.' ORDER BY cycle) FROM fuel_economy_values"
                .replace("ORDER BY cycle", "ORDER BY CASE cycle WHEN 'CITY' THEN 1 WHEN 'HIGHWAY' THEN 2 ELSE 3 END")));
    }

    @Test
    void trendsRecordsAreFinalAndOriginalStickerAndOtherSourcesAsPublished() throws Exception {
        int preliminaryTrends = source(db, TRENDS, "PRELIMINARY");
        refused("EPA Trends records must be from a FINAL model year; MY2024 is PRELIMINARY",
                "INSERT INTO fuel_economy_records (source_id, model_year, make_text, model_text, powertrain, "
                        + "powertrain_evidence, value_kind, raw_row) VALUES (" + preliminaryTrends + ", 2024, 'H', "
                        + "'C', 'GASOLINE', 'test', 'ORIGINAL_STICKER', '{}')");
        int finalTrends = source(db, TRENDS, "FINAL");
        refused("A record from a EPA_TRENDS source is ORIGINAL_STICKER, not AS_PUBLISHED",
                "INSERT INTO fuel_economy_records (source_id, model_year, make_text, model_text, powertrain, "
                        + "powertrain_evidence, value_kind, raw_row) VALUES (" + finalTrends + ", 2024, 'H', 'C', "
                        + "'GASOLINE', 'test', 'AS_PUBLISHED', '{}')");
        int feGov = source(db, FE_GOV, "FINAL");
        refused("A record from a FUELECONOMY_GOV_LIVE source is AS_PUBLISHED, not ORIGINAL_STICKER",
                "INSERT INTO fuel_economy_records (source_id, model_year, make_text, model_text, powertrain, "
                        + "powertrain_evidence, value_kind, raw_row) VALUES (" + feGov + ", 2024, 'H', 'C', "
                        + "'GASOLINE', 'test', 'ORIGINAL_STICKER', '{}')");
        refused("violates foreign key constraint",
                "INSERT INTO fuel_economy_records (source_id, model_year, make_text, model_text, powertrain, "
                        + "powertrain_evidence, value_kind, raw_row) VALUES (" + feGov + ", 2023, 'H', 'C', "
                        + "'GASOLINE', 'test', 'AS_PUBLISHED', '{}')");
    }

    @Test
    void anUnclassifiedRecordKeepsItsRawRowButHoldsNoMeasures() throws Exception {
        int record = record(db, source(db, FE_GOV, "FINAL"), null);
        refused("is unclassified: it keeps its raw row but no measure rows until classified",
                "INSERT INTO fuel_economy_values (record_id, measure, cycle, value, source_field, source_unit) "
                        + "VALUES (" + record + ", 'GASOLINE_MPG', 'CITY', 30, 'city08', 'mpg')");
        assertEquals("{\"test\": true}", query(db, "SELECT raw_row::text FROM fuel_economy_records WHERE id = "
                + record));
    }

    @Test
    void labelFiguresAreWholeAndOtherValuesAreKeptExactly() throws Exception {
        int gasoline = record(db, source(db, FE_GOV, "FINAL"), "GASOLINE");
        refused("fuel_economy_values_label_figures_are_whole",
                "INSERT INTO fuel_economy_values (record_id, measure, cycle, value, source_field, source_unit) "
                        + "VALUES (" + gasoline + ", 'GASOLINE_MPG', 'CITY', 30.5, 'city08', 'mpg')");
        int bev = record(db, source(db, FE_GOV, "FINAL"), "BEV");
        refused("fuel_economy_values_label_figures_are_whole",
                "INSERT INTO fuel_economy_values (record_id, measure, cycle, value, source_field, source_unit) "
                        + "VALUES (" + bev + ", 'ELECTRIC_MPGE', 'CITY', 131.9, 'city08', 'MPGe')");
        value(db, bev, "ELECTRIC_KWH_PER_100MI", "COMBINED", "25.375", "kWh/100mi");
        assertEquals("25.375", query(db, "SELECT value::text FROM fuel_economy_values WHERE record_id = " + bev));
    }

    @Test
    void eachPowertrainHoldsOnlyItsMeasuresAndTrendsKeepsItsUnits() throws Exception {
        int gasoline = record(db, source(db, FE_GOV, "FINAL"), "GASOLINE");
        refused("A GASOLINE record from FUELECONOMY_GOV_LIVE can't hold ELECTRIC_MPGE",
                "INSERT INTO fuel_economy_values VALUES (" + gasoline + ", 'ELECTRIC_MPGE', 'CITY', 100, 'f', 'u')");
        int bev = record(db, source(db, FE_GOV, "FINAL"), "BEV");
        refused("A BEV record from FUELECONOMY_GOV_LIVE can't hold GASOLINE_MPG",
                "INSERT INTO fuel_economy_values VALUES (" + bev + ", 'GASOLINE_MPG', 'CITY', 30, 'f', 'u')");
        int trendsBev = record(db, source(db, TRENDS, "FINAL"), "BEV");
        refused("can't hold ELECTRIC_RANGE_MI",
                "INSERT INTO fuel_economy_values VALUES (" + trendsBev + ", 'ELECTRIC_RANGE_MI', 'COMBINED', 300, "
                        + "'f', 'miles')");
        int trendsPhev = record(db, source(db, TRENDS, "FINAL"), "PHEV");
        refused("A PHEV record from EPA_TRENDS can't hold ELECTRIC_MPGE",
                "INSERT INTO fuel_economy_values VALUES (" + trendsPhev + ", 'ELECTRIC_MPGE', 'CITY', 100, 'f', 'MPG')");
        int trends = record(db, source(db, TRENDS, "FINAL"), "GASOLINE");
        refused("EPA Trends unit mpg does not fit GASOLINE_MPG",
                "INSERT INTO fuel_economy_values VALUES (" + trends + ", 'GASOLINE_MPG', 'CITY', 30, 'f', 'mpg')");
        refused("fuel_economy_values_total_range_is_combined",
                "INSERT INTO fuel_economy_values VALUES (" + record(db, source(db, FE_GOV, "FINAL"), "PHEV")
                        + ", 'TOTAL_RANGE_MI', 'CITY', 400, 'f', 'miles')");
    }

    @Test
    void anApprovedRecordsValuesCantGrow() throws Exception {
        int record = record(db, source(db, FE_GOV, "FINAL"), "GASOLINE");
        value(db, record, "GASOLINE_MPG", "CITY", "30", "mpg");
        value(db, record, "GASOLINE_MPG", "HIGHWAY", "38", "mpg");
        approvedMapping(db, SPORT, record);
        refused("has an approved mapping: its values can't grow",
                "INSERT INTO fuel_economy_values VALUES (" + record + ", 'GASOLINE_MPG', 'COMBINED', 33, 'f', 'mpg')");
    }

    // --- The powertrain claim ---

    @Test
    void onlyTheOwnerSetsAPowertrainClaimAndItNeedsAllItsEvidence() throws Exception {
        refused("Refused setting a powertrain claim: a RESEARCHER may not do this (allowed: OWNER)", RESEARCHER,
                "SELECT set_powertrain_claim(" + config(HATCH) + ", 'GASOLINE', 'doc', 'field: value', 'MY2024')");
        refused("Refused setting a powertrain claim: no actor for this change",
                "UPDATE configurations SET powertrain_claim = NULL, powertrain_claim_document = NULL, "
                        + "powertrain_claim_field = NULL, powertrain_claim_applicability = NULL "
                        + "WHERE public_id = '" + SPORT + "'");
        refused("configurations_powertrain_claim_has_evidence", OWNER,
                "SELECT set_powertrain_claim(" + config(HATCH) + ", 'GASOLINE', 'doc', NULL, 'MY2024')");
        refused("configurations_powertrain_claim_document_check", OWNER,
                "SELECT set_powertrain_claim(" + config(HATCH) + ", 'GASOLINE', '  ', 'field: value', 'MY2024')");
        assertEquals("CLAIM_SET OWNER test owner GASOLINE: test brochure, https://example.org/brochure / Engine type: "
                + "\"test value\" / MY2024, this configuration", query(db, "SELECT string_agg(event || ' ' "
                + "|| actor_role || ' ' || actor_name || ' ' || note, '; ') FROM fuel_economy_events"));
    }

    @Test
    void otherConfigurationChangesNeedNoActor() throws Exception {
        transaction(db, "UPDATE configurations SET nhtsa_recalls_model = 'CIVIC X' WHERE public_id = '" + SPORT + "'");
        assertEquals("CIVIC X", query(db, "SELECT nhtsa_recalls_model FROM configurations WHERE public_id = '"
                + SPORT + "'"));
    }

    // --- Mappings: proposed by a researcher or the owner, decided and withdrawn by the owner only ---

    @Test
    void aResearcherProposesAndOnlyTheOwnerApproves() throws Exception {
        int record = gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33);
        int mapping = propose(db, RESEARCHER, SPORT, record);
        assertEquals("PROPOSED test researcher RESEARCHER", query(db, "SELECT status || ' ' || proposed_by || ' ' "
                + "|| proposed_by_role FROM fuel_economy_mappings WHERE id = " + mapping));

        refused("a RESEARCHER may not do this (allowed: OWNER)", RESEARCHER,
                "SELECT approve_fuel_economy_mapping(" + mapping + ", 'looks right')");
        refused("a RESEARCHER may not do this (allowed: OWNER)", RESEARCHER,
                "UPDATE fuel_economy_mappings SET status = 'APPROVED', decision_note = 'x' WHERE id = " + mapping);

        approve(db, mapping);
        assertEquals("APPROVED test owner test: checked", query(db, "SELECT status || ' ' || decided_by || ' ' "
                + "|| decision_note FROM fuel_economy_mappings WHERE id = " + mapping));
        assertEquals("MAPPING_PROPOSED RESEARCHER; MAPPING_APPROVED OWNER", events());
    }

    @Test
    void researchNotesAreNeverAnApproval() throws Exception {
        int record = gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33);
        refused("A mapping starts as PROPOSED, not APPROVED", OWNER,
                "INSERT INTO fuel_economy_mappings (configuration_id, record_id, status, trim_coverage_note, "
                        + "engine_note) VALUES (" + config(SPORT) + ", " + record + ", 'APPROVED', 't', 'e')");
        refused("A new mapping has no decision or withdrawal", OWNER,
                "INSERT INTO fuel_economy_mappings (configuration_id, record_id, trim_coverage_note, engine_note, "
                        + "decided_by) VALUES (" + config(SPORT) + ", " + record + ", 't', 'e', 'someone')");
        refused("fuel_economy_mappings_trim_coverage_note_check", RESEARCHER,
                "SELECT propose_fuel_economy_mapping(" + config(SPORT) + ", " + record + ", ' ', 'engine')");
        int mapping = propose(db, RESEARCHER, SPORT, record);
        refused("selected mapping " + mapping + " is not eligible: status is PROPOSED, not APPROVED", OWNER,
                "SELECT select_fuel_economy_mapping(" + mapping + ")");
        assertEquals("31/40 none", published(db, SPORT), "the fixture MPG is untouched");
    }

    @Test
    void decisionsNeedANoteAndWithdrawalsAReason() throws Exception {
        int mapping = propose(db, RESEARCHER, SPORT, gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33));
        refused("the OWNER's approved needs a note", "SELECT assessment_act_as('OWNER', 'test owner')",
                "SELECT approve_fuel_economy_mapping(" + mapping + ", '  ')");
        approve(db, mapping);
        refused("withdrawing needs a reason", "SELECT assessment_act_as('OWNER', 'test owner')",
                "SELECT withdraw_fuel_economy_mapping(" + mapping + ", NULL)");
        refused("a RESEARCHER may not do this", RESEARCHER,
                "SELECT withdraw_fuel_economy_mapping(" + mapping + ", 'wrong trim')");
        transaction(db, OWNER, "SELECT withdraw_fuel_economy_mapping(" + mapping + ", 'test: wrong trim')");
        assertEquals("WITHDRAWN test owner test: wrong trim test: checked", query(db, "SELECT status || ' ' "
                + "|| withdrawn_by || ' ' || withdrawn_reason || ' ' || decision_note FROM fuel_economy_mappings"));
        assertEquals("MAPPING_PROPOSED RESEARCHER; MAPPING_APPROVED OWNER; MAPPING_WITHDRAWN OWNER", events());
    }

    @Test
    void aMappingsContentIsFrozenAndOnlyTheAllowedStepsExist() throws Exception {
        int mapping = propose(db, RESEARCHER, SPORT, gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33));
        refused("its content is frozen", OWNER,
                "UPDATE fuel_economy_mappings SET engine_note = 'changed' WHERE id = " + mapping);
        refused("can't go from PROPOSED to WITHDRAWN", OWNER,
                "UPDATE fuel_economy_mappings SET status = 'WITHDRAWN', withdrawn_reason = 'x' WHERE id = " + mapping);
        transaction(db, OWNER, "SELECT reject_fuel_economy_mapping(" + mapping + ", 'test: other engine')");
        refused("can't go from REJECTED to APPROVED", OWNER,
                "UPDATE fuel_economy_mappings SET status = 'APPROVED' WHERE id = " + mapping);
        refused("DELETE on fuel_economy_mappings refused", "DELETE FROM fuel_economy_mappings");
    }

    @Test
    void onlyOneOpenMappingPerPairButARejectedOneCanBeProposedAgain() throws Exception {
        int record = gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33);
        int first = propose(db, RESEARCHER, SPORT, record);
        refused("fuel_economy_mappings_one_open", RESEARCHER, proposal(SPORT, record));
        transaction(db, OWNER, "SELECT reject_fuel_economy_mapping(" + first + ", 'test: notes incomplete')");
        int second = propose(db, RESEARCHER, SPORT, record);
        assertTrue(second > first);
    }

    // --- Who is acting (Requirement B) ---

    @Test
    void aMissingOrUnrecognizedActorIsRefused() throws Exception {
        int record = gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33);
        refused("Refused proposing a fuel-economy mapping: no actor for this change", proposal(SPORT, record));
        refused("ADMIN is not a recognized actor role",
                "SELECT set_config('carmatch.actor_role', 'ADMIN', true), set_config('carmatch.actor_name', 'x', true)",
                proposal(SPORT, record));
        refused("no actor for this change",
                "SELECT set_config('carmatch.actor_role', 'OWNER', true), set_config('carmatch.actor_name', '  ', true)",
                proposal(SPORT, record));
        refused("Unknown actor role owner", "SELECT assessment_act_as('owner', 'lower case')",
                proposal(SPORT, record));
    }

    @Test
    void anActorLastsOnlyForItsTransaction() throws Exception {
        int record = gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33);
        transaction(db, OWNER);
        refused("no actor for this change", proposal(SPORT, record));
    }

    @Test
    void everyOwnerStepRefusesAResearcher() throws Exception {
        int record = gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33);
        int mapping = approvedMapping(db, SPORT, record);
        select(db, mapping);
        for (String sql : new String[] {
                "SELECT select_fuel_economy_mapping(" + mapping + ")",
                "SELECT clear_fuel_economy_selection(" + config(SPORT) + ")",
                "UPDATE car_specs SET fuel_economy_mapping_id = NULL, mpg_city = NULL, mpg_highway = NULL",
                "SELECT suspend_fuel_economy('RECORD', " + record + ", 'SOURCE_CORRECTION', 'x')",
                "SELECT reject_fuel_economy_mapping(" + mapping + ", 'x')"}) {
            SQLException e = assertThrows(SQLException.class, () -> transaction(db, RESEARCHER, sql));
            assertTrue(e.getMessage().contains("a RESEARCHER may not do this (allowed: OWNER)")
                    || e.getMessage().contains("can't go from APPROVED to REJECTED"), sql + ": " + e.getMessage());
        }
        transaction(db, OWNER, "SELECT suspend_fuel_economy('RECORD', " + record + ", 'SOURCE_CORRECTION', 'x')");
        refused("a RESEARCHER may not do this (allowed: OWNER)", RESEARCHER,
                "SELECT lift_fuel_economy_suspension(" + lastSuspension() + ", 'x')");
    }

    // --- The facts a mapping is checked against (L1-L5) ---

    /** Approving the proposal is refused with {@code expected}; the proposal itself is allowed. */
    private void approvalRefused(int record, String expected, String... resolutions) throws Exception {
        String args = resolutions.length == 0 ? "" : ", " + String.join(", ", resolutions);
        int mapping = Integer.parseInt(transaction(db, RESEARCHER, "SELECT propose_fuel_economy_mapping("
                + config(SPORT) + ", " + record + ", 'test: trim', 'test: engine'" + args + ")"));
        refused("approved mapping " + mapping + ": " + expected, OWNER,
                "SELECT approve_fuel_economy_mapping(" + mapping + ", 'test')");
        transaction(db, OWNER, "SELECT reject_fuel_economy_mapping(" + mapping + ", 'test: mismatch')");
    }

    @Test
    void aMappingMustFitTheConfigurationsModelYearDrivetrainAndTransmission() throws Exception {
        int other = source(db, FE_GOV, "FINAL");
        transaction(db, "INSERT INTO fuel_economy_source_years VALUES (" + other + ", 2023, 'FINAL', 'test', now())");
        int lastYear = Integer.parseInt(transaction(db, "INSERT INTO fuel_economy_records (source_id, model_year, "
                + "make_text, model_text, powertrain, powertrain_evidence, drivetrain, transmission, cylinders, "
                + "value_kind, raw_row) VALUES (" + other + ", 2023, 'H', 'C', 'GASOLINE', 'test', 'FWD', 'CVT', 4, "
                + "'AS_PUBLISHED', '{}') RETURNING id"));
        approvalRefused(lastYear, "model year: the record is MY2023, the configuration MY2024");

        int source = source(db, FE_GOV, "FINAL");
        approvalRefused(record(db, source, "GASOLINE", "'AWD'", "'CVT'", "4"),
                "drivetrain: the record states AWD, the configuration is FWD");
        approvalRefused(record(db, source, "GASOLINE", "NULL", "'CVT'", "4"),
                "drivetrain: the record does not state it unambiguously; a drivetrain resolution is required");
        approvalRefused(record(db, source, "GASOLINE", "'FWD'", "'CVT'", "4"),
                "drivetrain: a resolution is given although the record states its drivetrain", "'test: FWD'");
        approvalRefused(record(db, source, "GASOLINE", "'FWD'", "'MANUAL'", "4"),
                "transmission: the record states MANUAL, the configuration is CVT");
        approvalRefused(record(db, source, "GASOLINE", "'FWD'", "NULL", "4"),
                "transmission: the record does not state it unambiguously; a transmission resolution is required");
        approvalRefused(record(db, source, "GASOLINE", "'FWD'", "'CVT'", "6"),
                "cylinders: the record states 6, the catalogue has 4");

        int ambiguous = record(db, source, "GASOLINE", "NULL", "NULL", "4");
        gasolineMpg(db, ambiguous, 30, 38, 33);
        int resolved = Integer.parseInt(transaction(db, RESEARCHER, "SELECT propose_fuel_economy_mapping("
                + config(SPORT) + ", " + ambiguous + ", 'test: trim', 'test: engine', "
                + "'test: 4WD or AWD resolved by the window sticker', 'test: AM-S7 resolved by the build sheet')"));
        approve(db, resolved);
        select(db, resolved);
        assertEquals("30/38 " + resolved, published(db, SPORT));
    }

    @Test
    void thePowertrainIsCheckedOnlyAgainstTheEvidencedClaim() throws Exception {
        int source = source(db, FE_GOV, "FINAL");
        approvalRefused(record(db, source, null), "powertrain: the record is unclassified");
        approvalRefused(record(db, source, "BEV", "'FWD'", "'CVT'", "NULL"),
                "powertrain: the record is BEV, the configuration's claim is GASOLINE");
        transaction(db, OWNER, "SELECT set_powertrain_claim(" + config(SPORT) + ", NULL, NULL, NULL, NULL)");
        approvalRefused(record(db, source, "GASOLINE"), "powertrain: the configuration has no evidenced powertrain claim");
    }

    /**
     * Cylinder count is never a powertrain indicator (owner, 2026-12-29): a BEV mapping is approved on the evidenced
     * claim alone whatever the catalogue's cylinder count, and a cylinder count of 0 proves nothing without a claim.
     */
    @Test
    void cylinderCountNeverEstablishesAPowertrain() throws Exception {
        transaction(db, OWNER, "SELECT set_powertrain_claim(" + config(HATCH) + ", 'BEV', 'test brochure', "
                + "'Powertrain: \"electric\"', 'MY2024 hatch')");
        int bev = record(db, source(db, FE_GOV, "FINAL"), "BEV", "'FWD'", "'CVT'", "NULL");
        int mapping = approvedMapping(db, HATCH, bev);
        select(db, mapping);
        assertEquals("-/- " + mapping, published(db, HATCH), "a BEV publishes no gasoline MPG");

        transaction(db, "UPDATE car_specs SET engine_cylinders = 0 WHERE configuration_id = " + config(SPORT));
        transaction(db, OWNER, "SELECT set_powertrain_claim(" + config(SPORT) + ", NULL, NULL, NULL, NULL)");
        int other = Integer.parseInt(transaction(db, RESEARCHER, proposal(SPORT, bev)));
        refused("powertrain: the configuration has no evidenced powertrain claim", OWNER,
                "SELECT approve_fuel_economy_mapping(" + other + ", 'test')");
    }

    @Test
    void factsCantChangeUnderAnApprovedMapping() throws Exception {
        int mapping = approvedMapping(db, SPORT, gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33));
        refused("approved mapping " + mapping + ": drivetrain: the record states FWD, the configuration is AWD",
                "UPDATE configurations SET drivetrain = 'AWD' WHERE public_id = '" + SPORT + "'");
        refused("approved mapping " + mapping + ": powertrain: the record is GASOLINE, the configuration's claim is "
                + "PHEV", OWNER, "SELECT set_powertrain_claim(" + config(SPORT) + ", 'PHEV', 'd', 'f', 'a')");
        refused("approved mapping " + mapping + ": model year",
                "UPDATE model_years SET year = 2025 WHERE id = (SELECT model_year_id FROM trims t JOIN configurations c"
                        + " ON c.trim_id = t.id WHERE c.public_id = '" + SPORT + "')");
        refused("approved mapping " + mapping + ": cylinders",
                "UPDATE car_specs SET engine_cylinders = 6 WHERE configuration_id = " + config(SPORT));
    }

    // --- Selection ---

    @Test
    void selectingCopiesTheRecordsGasolineMpgExactlyAndRecordsIt() throws Exception {
        int mapping = approvedMapping(db, SPORT, gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33));
        assertEquals(SPORT, transaction(db, OWNER, "SELECT select_fuel_economy_mapping(" + mapping + ")"));
        assertEquals("30/38 " + mapping, published(db, SPORT));
        assertEquals("", problems(db, SPORT));
        assertEquals("MAPPING_PROPOSED RESEARCHER; MAPPING_APPROVED OWNER; SELECTED OWNER 30/38", events());
    }

    @Test
    void publishedMpgCanOnlyBeTheSelectedRecords() throws Exception {
        int mapping = approvedMapping(db, SPORT, gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33));
        select(db, mapping);
        refused("published MPG 31/38 differs from the selected record's 30/38",
                "UPDATE car_specs SET mpg_city = 31 WHERE configuration_id = " + config(SPORT));
        refused("car_specs_mpg_both_or_neither",
                "UPDATE car_specs SET mpg_city = NULL WHERE configuration_id = " + config(SPORT));
        refused("violates foreign key constraint \"car_specs_fuel_economy_mapping_is_own\"", OWNER,
                "UPDATE car_specs SET fuel_economy_mapping_id = " + mapping + " WHERE configuration_id = "
                        + config(HATCH));
        refused("a RESEARCHER may not do this", RESEARCHER,
                "UPDATE car_specs SET fuel_economy_mapping_id = NULL WHERE configuration_id = " + config(SPORT));
    }

    @Test
    void aGasolineRecordWithoutCityAndHighwayIsNotEligible() throws Exception {
        int record = record(db, source(db, FE_GOV, "FINAL"), "GASOLINE");
        value(db, record, "GASOLINE_MPG", "CITY", "30", "mpg");
        int mapping = approvedMapping(db, SPORT, record);
        refused("the record has no gasoline MPG for both city and highway", OWNER,
                "SELECT select_fuel_economy_mapping(" + mapping + ")");
        assertEquals("31/40 none", published(db, SPORT));
    }

    @Test
    void electricRecordsPublishNoGasolineMpgNotEvenAPhevsGasolineMode() throws Exception {
        transaction(db, OWNER, "SELECT set_powertrain_claim(" + config(SPORT) + ", 'PHEV', 'test brochure', "
                + "'Powertrain: \"plug-in hybrid\"', 'MY2024 sport')");
        int phev = record(db, source(db, FE_GOV, "FINAL"), "PHEV");
        gasolineMpg(db, phev, 41, 38, 40);
        value(db, phev, "COMPOSITE_MPGE", "COMBINED", "75", "MPGe");
        int mapping = approvedMapping(db, SPORT, phev);
        select(db, mapping);
        assertEquals("-/- " + mapping, published(db, SPORT));
        refused("a PHEV record publishes no gasoline MPG; MPG must be empty",
                "UPDATE car_specs SET mpg_city = 41, mpg_highway = 38 WHERE configuration_id = " + config(SPORT));
    }

    @Test
    void clearingAndWithdrawingLeaveTheFuelEconomyNotAssessed() throws Exception {
        int mapping = approvedMapping(db, SPORT, gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33));
        select(db, mapping);
        transaction(db, OWNER, "SELECT clear_fuel_economy_selection(" + config(SPORT) + ")");
        assertEquals("-/- none", published(db, SPORT));
        refused("has no fuel-economy selection to clear", OWNER,
                "SELECT clear_fuel_economy_selection(" + config(SPORT) + ")");

        select(db, mapping);
        transaction(db, OWNER, "SELECT withdraw_fuel_economy_mapping(" + mapping + ", 'test: wrong trim')");
        assertEquals("-/- none", published(db, SPORT));
        refused("status is WITHDRAWN, not APPROVED", OWNER, "SELECT select_fuel_economy_mapping(" + mapping + ")");
        assertTrue(events().endsWith("SELECTION_CLEARED OWNER; SELECTED OWNER 30/38; SELECTION_CLEARED OWNER; "
                + "MAPPING_WITHDRAWN OWNER"), events());
    }

    // --- Requirement C: one eligibility definition, the Trends fallback, preliminary years ---

    @Test
    void aPreliminaryFuelEconomyGovRecordIsEligibleInATestCatalogue() throws Exception {
        int mapping = approvedMapping(db, SPORT, gasolineRecord(db, FE_GOV, "PRELIMINARY", 30, 38, 33));
        select(db, mapping);
        assertEquals("30/38 " + mapping, published(db, SPORT));
        assertEquals("PRELIMINARY", query(db, "SELECT y.year_status FROM car_specs cs JOIN fuel_economy_mappings fm "
                + "ON fm.id = cs.fuel_economy_mapping_id JOIN fuel_economy_records fr ON fr.id = fm.record_id "
                + "JOIN fuel_economy_source_years y ON (y.source_id, y.model_year) = (fr.source_id, fr.model_year) "
                + "WHERE cs.configuration_id = " + config(SPORT)), "the status stays visible, never FINAL");
    }

    @Test
    void anEligibleFuelEconomyGovMappingBlocksTheTrendsFallback() throws Exception {
        int feGov = approvedMapping(db, SPORT, gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33));
        int trends = approvedMapping(db, SPORT, gasolineRecord(db, TRENDS, "FINAL", 29, 37, 32));
        refused("EPA Trends is a fallback: mapping " + feGov + " to a fueleconomy.gov record is eligible", OWNER,
                "SELECT select_fuel_economy_mapping(" + trends + ")");
        select(db, feGov);
        assertEquals("30/38 " + feGov, published(db, SPORT));
    }

    @Test
    void ineligibleFuelEconomyGovMappingsDoNotBlockTheTrendsFallback() throws Exception {
        int trends = approvedMapping(db, SPORT, gasolineRecord(db, TRENDS, "FINAL", 29, 37, 32));
        // proposed only, rejected, suspended, and lacking highway MPG: none is eligible, so none blocks Trends
        propose(db, RESEARCHER, SPORT, gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33));
        int rejected = propose(db, RESEARCHER, SPORT, gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33));
        transaction(db, OWNER, "SELECT reject_fuel_economy_mapping(" + rejected + ", 'test: other trim')");
        int suspended = approvedMapping(db, SPORT, gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33));
        transaction(db, OWNER, "SELECT suspend_fuel_economy('MAPPING', " + suspended + ", 'RELIABILITY_CONCERN', "
                + "'test: value under review')");
        int cityOnly = record(db, source(db, FE_GOV, "FINAL"), "GASOLINE");
        value(db, cityOnly, "GASOLINE_MPG", "CITY", "30", "mpg");
        approvedMapping(db, SPORT, cityOnly);

        select(db, trends);
        assertEquals("29/37 " + trends, published(db, SPORT));
        assertEquals("", problems(db, SPORT));
    }

    @Test
    void approvingAFuelEconomyGovMappingWhileTrendsIsSelectedNeedsTheSwitchInTheSameTransaction() throws Exception {
        int trends = approvedMapping(db, SPORT, gasolineRecord(db, TRENDS, "FINAL", 29, 37, 32));
        select(db, trends);
        int feGov = propose(db, RESEARCHER, SPORT, gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33));
        refused("EPA Trends is a fallback: mapping " + feGov, OWNER,
                "SELECT approve_fuel_economy_mapping(" + feGov + ", 'test: checked')");
        transaction(db, OWNER, "SELECT approve_fuel_economy_mapping(" + feGov + ", 'test: checked')",
                "SELECT select_fuel_economy_mapping(" + feGov + ")");
        assertEquals("30/38 " + feGov, published(db, SPORT));
    }

    // --- Suspensions ---

    @Test
    void aSuspensionClearsTheSelectionsItReachesAndChoosesNothingElse() throws Exception {
        int feGovRecord = gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33);
        int feGov = approvedMapping(db, SPORT, feGovRecord);
        int trends = approvedMapping(db, SPORT, gasolineRecord(db, TRENDS, "FINAL", 29, 37, 32));
        select(db, feGov);

        assertEquals("{" + SPORT + "}", transaction(db, OWNER, "SELECT suspend_fuel_economy('RECORD', " + feGovRecord
                + ", 'SOURCE_CORRECTION', 'test: EPA corrected this row')"));
        assertEquals("-/- none", published(db, SPORT), "not assessed; Trends is not chosen automatically");
        refused("suspended (suspension " + lastSuspension() + ")", OWNER,
                "SELECT select_fuel_economy_mapping(" + feGov + ")");

        select(db, trends);   // the owner's deliberate replacement, allowed now that fueleconomy.gov is suspended
        assertEquals("29/37 " + trends, published(db, SPORT));
        assertEquals("1", query(db, "SELECT count(*) FROM fuel_economy_records WHERE id = " + feGovRecord),
                "the suspended record is kept");
    }

    @Test
    void suspendingASourceReachesEveryConfigurationMappedToIt() throws Exception {
        int source = source(db, FE_GOV, "FINAL");
        transaction(db, OWNER, "SELECT set_powertrain_claim(" + config(HATCH) + ", 'GASOLINE', 'test brochure', "
                + "'Engine: \"gasoline\"', 'MY2024 hatch')");
        int sportRecord = record(db, source, "GASOLINE");
        gasolineMpg(db, sportRecord, 30, 38, 33);
        int hatchRecord = record(db, source, "GASOLINE");
        gasolineMpg(db, hatchRecord, 29, 36, 32);
        select(db, approvedMapping(db, SPORT, sportRecord));
        select(db, approvedMapping(db, HATCH, hatchRecord));

        assertEquals("{" + HATCH + "," + SPORT + "}", transaction(db, OWNER, "SELECT suspend_fuel_economy('SOURCE', "
                + source + ", 'RELIABILITY_CONCERN', 'test: file under review')"));
        assertEquals("-/- none", published(db, SPORT));
        assertEquals("-/- none", published(db, HATCH));
    }

    @Test
    void liftingASuspensionRepublishesNothingAndRestoresPrecedence() throws Exception {
        int feGovRecord = gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33);
        int feGov = approvedMapping(db, SPORT, feGovRecord);
        int trends = approvedMapping(db, SPORT, gasolineRecord(db, TRENDS, "FINAL", 29, 37, 32));
        transaction(db, OWNER, "SELECT suspend_fuel_economy('MAPPING', " + feGov + ", 'CONFIGURATION_MISMATCH', "
                + "'test: trim coverage in doubt')");
        String suspension = lastSuspension();
        select(db, trends);

        refused("EPA Trends is a fallback: mapping " + feGov, OWNER,
                "SELECT lift_fuel_economy_suspension(" + suspension + ", 'test: coverage confirmed')");
        transaction(db, OWNER, "SELECT lift_fuel_economy_suspension(" + suspension + ", 'test: coverage confirmed')",
                "SELECT select_fuel_economy_mapping(" + feGov + ")");
        assertEquals("30/38 " + feGov, published(db, SPORT));
        assertEquals("test owner test: coverage confirmed", query(db, "SELECT lifted_by || ' ' || lift_reason "
                + "FROM fuel_economy_suspensions WHERE id = " + suspension));
    }

    @Test
    void aSuspensionNeedsAReasonIsLiftedOnceAndIsOtherwiseFrozen() throws Exception {
        int record = gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33);
        refused("fuel_economy_suspensions_reason_kind_check", OWNER,
                "SELECT suspend_fuel_economy('RECORD', " + record + ", 'BAD_DATA', 'x')");
        refused("A suspension needs a reason", "SELECT assessment_act_as('OWNER', 'test owner')",
                "SELECT suspend_fuel_economy('RECORD', " + record + ", 'SOURCE_CORRECTION', ' ')");
        refused("A suspension targets a SOURCE, RECORD or MAPPING, not VALUE", OWNER,
                "SELECT suspend_fuel_economy('VALUE', " + record + ", 'SOURCE_CORRECTION', 'x')");
        transaction(db, OWNER, "SELECT suspend_fuel_economy('RECORD', " + record + ", 'SOURCE_CORRECTION', 'test')");
        String id = lastSuspension();
        refused("only lifting it is allowed", OWNER,
                "UPDATE fuel_economy_suspensions SET reason = 'changed' WHERE id = " + id);
        refused("Lifting suspension " + id + " needs a reason", "SELECT assessment_act_as('OWNER', 'test owner')",
                "SELECT lift_fuel_economy_suspension(" + id + ", NULL)");
        transaction(db, OWNER, "SELECT lift_fuel_economy_suspension(" + id + ", 'test: confirmed')");
        refused("was already lifted", OWNER, "SELECT lift_fuel_economy_suspension(" + id + ", 'again')");
        refused("DELETE on fuel_economy_suspensions refused", "DELETE FROM fuel_economy_suspensions");
        assertEquals("SUSPENDED OWNER; SUSPENSION_LIFTED OWNER", events());
    }

    // --- Differences and history ---

    @Test
    void differencesBetweenResearchedSourcesAreKeptAndShown() throws Exception {
        approvedMapping(db, SPORT, gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33));
        approvedMapping(db, SPORT, gasolineRecord(db, TRENDS, "FINAL", 29, 38, 32));
        assertEquals("CITY FUELECONOMY_GOV_LIVE 30 EPA_TRENDS 29 ORIGINAL_STICKER; COMBINED FUELECONOMY_GOV_LIVE 33 "
                + "EPA_TRENDS 32 ORIGINAL_STICKER", query(db, "SELECT string_agg(concat_ws(' ', cycle, source_kind_a, "
                + "value_a, source_kind_b, value_b, value_kind_b), '; ' ORDER BY cycle) FROM fuel_economy_differences "
                + "WHERE public_id = '" + SPORT + "'"));
    }

    @Test
    void theHistoryIsWrittenOnlyByTheDatabaseAndNeverChanged() throws Exception {
        approvedMapping(db, SPORT, gasolineRecord(db, FE_GOV, "FINAL", 30, 38, 33));
        refused("fuel_economy_events is written by the database itself", OWNER,
                "INSERT INTO fuel_economy_events (event, actor_name, actor_role) VALUES ('SELECTED', 'x', 'OWNER')");
        refused("UPDATE on fuel_economy_events refused", "UPDATE fuel_economy_events SET note = 'changed'");
        refused("DELETE on fuel_economy_events refused", "DELETE FROM fuel_economy_events");
    }

    // --- The REAL catalogue can't publish development-only data ---

    @Test
    void theRealCatalogueRefusesDevelopmentOnlySourcesAndUnsourcedMpg() throws Exception {
        DataSource real = TestDatabase.migratedDatabase("car_dealership_fe_real_test");
        execute(real, "INSERT INTO catalogue_info (kind) VALUES ('REAL')");   // a test can't use init REAL
        IllegalArgumentException loader = assertThrows(IllegalArgumentException.class,
                () -> new CatalogueLoader(real).load(cars(CIVIC)));
        assertEquals("REAL catalogue MPG needs a linked, approved fuel-economy record; leave mpg_city and "
                + "mpg_highway empty for: " + SPORT, loader.getMessage());
        assertEquals("0", query(real, "SELECT count(*) FROM configurations"), "nothing was loaded");
        new CatalogueLoader(real).load(cars(CIVIC.replace(",158,31,40,", ",158,,,")));
        claim(real, SPORT, "GASOLINE");

        refusedIn(real, "Refused recording a development-only fuel economy source: this is a REAL catalogue",
                "INSERT INTO fuel_economy_sources (source_kind, original_url, retrieved_at, sha256, size_bytes, "
                        + "approved_use, limitations, notes) VALUES ('FUELECONOMY_GOV_LIVE', 'https://example.org', "
                        + "now(), md5('a') || md5('b'), 1, 'DEVELOPMENT_ONLY', 'test', 'test')");
        refusedIn(real, "the REAL catalogue has MPG without a selected, approved fuel-economy source record",
                "UPDATE car_specs SET mpg_city = 30, mpg_highway = 38");

        // Even past the source guard (a superuser disabling it), the selection is refused.
        execute(real, "ALTER TABLE fuel_economy_sources DISABLE TRIGGER fuel_economy_sources_before_insert");
        int mapping;
        try {
            mapping = approvedMapping(real, SPORT, gasolineRecord(real, FE_GOV, "FINAL", 30, 38, 33));
        } finally {
            execute(real, "ALTER TABLE fuel_economy_sources ENABLE TRIGGER fuel_economy_sources_before_insert");
        }
        refusedIn(real, "its source is approved for development only; the REAL catalogue can't publish it", OWNER,
                "SELECT select_fuel_economy_mapping(" + mapping + ")");
        assertEquals("-/- none", published(real, SPORT));
    }

    /** Requirement C: the application refuses what the database's own check refuses, with the same reasons. */
    @Test
    void theApplicationRefusesToReadMpgTheDatabaseCheckRefuses() throws Exception {
        DataSource real = TestDatabase.migratedDatabase("car_dealership_fe_real_test");
        execute(real, "INSERT INTO catalogue_info (kind) VALUES ('REAL')");
        new CatalogueLoader(real).load(cars(CIVIC.replace(",158,31,40,", ",158,,,")));
        assertEquals(1, new JdbcCarRepository(real).findAll().size());

        execute(real, "ALTER TABLE car_specs DISABLE TRIGGER car_specs_fuel_economy_check");
        try {
            execute(real, "UPDATE car_specs SET mpg_city = 30, mpg_highway = 38");
        } finally {
            execute(real, "ALTER TABLE car_specs ENABLE TRIGGER car_specs_fuel_economy_check");
        }
        RepositoryException e = assertThrows(RepositoryException.class, () -> new JdbcCarRepository(real).findAll());
        assertTrue(e.getMessage().contains("Refusing to read car " + SPORT + ": its fuel economy fails the database's "
                + "check (the REAL catalogue has MPG without a selected, approved fuel-economy source record)"),
                e.getMessage());
    }
}
