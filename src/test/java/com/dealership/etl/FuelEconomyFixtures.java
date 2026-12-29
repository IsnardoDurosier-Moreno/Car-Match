package com.dealership.etl;

import javax.sql.DataSource;
import java.sql.SQLException;

import static com.dealership.etl.AssessmentFixtures.transaction;

/**
 * Made-up fuel-economy source data for the V5 tests, written with plain SQL as psql would. Nothing here is real EPA
 * data: values, URLs and hashes are invented, and every source is DEVELOPMENT_ONLY in a TEST catalogue.
 */
final class FuelEconomyFixtures {

    static final String OWNER = AssessmentFixtures.OWNER;
    static final String RESEARCHER = AssessmentFixtures.RESEARCHER;

    static final String FE_GOV = "FUELECONOMY_GOV_LIVE";
    static final String TRENDS = "EPA_TRENDS";

    /** The test catalogue's configuration (EtlTestData.CIVIC): MY2024, FWD, CVT, 4 cylinders, fixture MPG 31/40. */
    static final String SPORT = "t-civic-sport-2024";

    private FuelEconomyFixtures() {
    }

    /** A source of {@code kind} whose MY2024 has {@code yearStatus}; returns its id. */
    static int source(DataSource db, String kind, String yearStatus) throws SQLException {
        boolean archived = kind.equals("FUELECONOMY_GOV_ARCHIVED");
        String id = transaction(db,
                "INSERT INTO fuel_economy_sources (source_kind, original_url, archived_url, snapshot_at, retrieved_at, "
                        + "sha256, size_bytes, approved_use, limitations, notes) VALUES ('" + kind + "', "
                        + "'https://example.org/test.csv', " + (archived ? "'https://example.org/archive'" : "NULL")
                        + ", " + (archived ? "'2026-12-01T00:00:00Z'" : "NULL") + ", '2026-12-28T12:00:00Z', "
                        + "md5(random()::text) || md5(random()::text), 1000, 'DEVELOPMENT_ONLY', "
                        + "'test limitations', 'test source') RETURNING id",
                "INSERT INTO fuel_economy_source_years (source_id, model_year, year_status, status_evidence, checked_at) "
                        + "VALUES (currval('fuel_economy_sources_id_seq'), 2024, '" + yearStatus + "', "
                        + "'test: stated by the source', '2026-12-28T12:00:00Z')",
                "SELECT currval('fuel_economy_sources_id_seq')");
        return Integer.parseInt(id);
    }

    /**
     * A MY2024 record of {@code source} with the Civic's facts (FWD, CVT, 4 cylinders); returns its id. A NULL
     * powertrain is passed as {@code null}.
     */
    static int record(DataSource db, int source, String powertrain) throws SQLException {
        return record(db, source, powertrain, "'FWD'", "'CVT'", "4");
    }

    /** A record with the given SQL literals for drivetrain, transmission and cylinders. */
    static int record(DataSource db, int source, String powertrain, String drivetrain, String transmission,
                      String cylinders) throws SQLException {
        String valueKind = transaction(db, "SELECT CASE source_kind WHEN 'EPA_TRENDS' THEN 'ORIGINAL_STICKER' "
                + "ELSE 'AS_PUBLISHED' END FROM fuel_economy_sources WHERE id = " + source);
        return Integer.parseInt(transaction(db,
                "INSERT INTO fuel_economy_records (source_id, model_year, make_text, model_text, powertrain, "
                        + "powertrain_evidence, drivetrain, transmission, cylinders, value_kind, raw_row) VALUES ("
                        + source + ", 2024, 'Honda', 'Civic 4Dr', "
                        + (powertrain == null ? "NULL" : "'" + powertrain + "'")
                        + ", 'test: atvType and fuelType fields', " + drivetrain + ", " + transmission + ", "
                        + cylinders + ", '" + valueKind + "', '{\"test\": true}') RETURNING id"));
    }

    /** One measure row; the unit is what the source would state ('MPG' for Trends). */
    static void value(DataSource db, int record, String measure, String cycle, String value, String unit)
            throws SQLException {
        transaction(db, "INSERT INTO fuel_economy_values (record_id, measure, cycle, value, source_field, source_unit) "
                + "VALUES (" + record + ", '" + measure + "', '" + cycle + "', " + value + ", 'test_field', '" + unit
                + "')");
    }

    /** City and highway gasoline MPG, plus combined, in the source's unit. */
    static void gasolineMpg(DataSource db, int record, int city, int highway, int combined) throws SQLException {
        value(db, record, "GASOLINE_MPG", "CITY", String.valueOf(city), "MPG");
        value(db, record, "GASOLINE_MPG", "HIGHWAY", String.valueOf(highway), "MPG");
        value(db, record, "GASOLINE_MPG", "COMBINED", String.valueOf(combined), "MPG");
    }

    /** A gasoline record of a new source with MPG city/highway/combined; returns the record id. */
    static int gasolineRecord(DataSource db, String kind, String yearStatus, int city, int highway, int combined)
            throws SQLException {
        int record = record(db, source(db, kind, yearStatus), "GASOLINE");
        gasolineMpg(db, record, city, highway, combined);
        return record;
    }

    /** The OWNER's evidenced powertrain claim on a configuration. */
    static void claim(DataSource db, String publicId, String powertrain) throws SQLException {
        transaction(db, OWNER, "SELECT set_powertrain_claim(" + config(publicId) + ", '" + powertrain + "', "
                + "'test brochure, https://example.org/brochure', 'Engine type: \"test value\"', "
                + "'MY2024, this configuration')");
    }

    static String config(String publicId) {
        return "(SELECT id FROM configurations WHERE public_id = '" + publicId + "')";
    }

    /** Proposes a mapping as {@code actor} with the record's facts stated; returns its id. */
    static int propose(DataSource db, String actor, String publicId, int record) throws SQLException {
        return Integer.parseInt(transaction(db, actor, proposal(publicId, record)));
    }

    static String proposal(String publicId, int record) {
        return "SELECT propose_fuel_economy_mapping(" + config(publicId) + ", " + record
                + ", 'test: covers this trim', 'test: same engine')";
    }

    static void approve(DataSource db, int mapping) throws SQLException {
        transaction(db, OWNER, "SELECT approve_fuel_economy_mapping(" + mapping + ", 'test: checked')");
    }

    /** Proposed by a researcher, approved by the owner; returns the mapping id. */
    static int approvedMapping(DataSource db, String publicId, int record) throws SQLException {
        int mapping = propose(db, RESEARCHER, publicId, record);
        approve(db, mapping);
        return mapping;
    }

    static void select(DataSource db, int mapping) throws SQLException {
        transaction(db, OWNER, "SELECT select_fuel_economy_mapping(" + mapping + ")");
    }

    /** The published MPG and selection of a configuration, as "city/highway mapping". */
    static String published(DataSource db, String publicId) throws Exception {
        return EtlTestData.query(db, "SELECT coalesce(cs.mpg_city::text, '-') || '/' || coalesce(cs.mpg_highway::text,"
                + " '-') || ' ' || coalesce(cs.fuel_economy_mapping_id::text, 'none') FROM car_specs cs WHERE "
                + "cs.configuration_id = " + config(publicId));
    }

    static String problems(DataSource db, String publicId) throws Exception {
        return EtlTestData.query(db, "SELECT array_to_string(fuel_economy_problems(" + config(publicId) + "), '; ')");
    }
}
