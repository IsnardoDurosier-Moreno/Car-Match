package com.dealership.etl;

import com.dealership.config.CatalogueInfo;
import com.dealership.etl.FuelEconomyGovVehicles.Value;
import com.dealership.etl.FuelEconomyGovVehicles.Vehicle;
import com.dealership.etl.FuelEconomySourceManifest.Source;
import com.dealership.etl.FuelEconomySourceManifest.YearStatus;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Loads one checked source file into the V5 tables, for the model years asked for, in one transaction: a failure
 * anywhere writes nothing. The database's own rules (V5 triggers) still apply to every row; this class only writes
 * what the file says.
 * <ul>
 *   <li>One file is one {@code fuel_economy_sources} row, found again by its SHA-256. Importing the same file again
 *       reuses that row and skips the years already loaded, so a re-run changes nothing. More years can be added to
 *       the same source later.</li>
 *   <li>A model year is loaded whole: its {@code fuel_economy_source_years} row (status and evidence from the
 *       manifest) and every record of that year, with its values.</li>
 *   <li>DEMO and TEST catalogues only: V5 refuses development-only sources in REAL, and this class says so first.</li>
 * </ul>
 */
public class FuelEconomyImporter {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final DataSource dataSource;

    public FuelEconomyImporter(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** What one import did. {@code loaded} has the records of the years written by this run only. */
    public record Result(int sourceId, boolean newSource, List<Integer> yearsLoaded, List<Integer> yearsAlreadyLoaded,
                         List<Integer> yearsWithoutRows, List<Vehicle> loaded, int valuesWritten,
                         int approvedDifferences) {
    }

    /**
     * @param years the model years to load; empty = every model year in the target catalogue
     * @throws IllegalStateException if the catalogue is REAL, if no model years are known, or if the database refuses
     *                               a row (nothing is written)
     */
    public Result load(Source source, List<Vehicle> vehicles, Set<Integer> years) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Result result = load(conn, source, vehicles, years);
                conn.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Fuel economy not imported, nothing was written: "
                    + Objects.requireNonNullElse(e.getMessage(), e.toString()), e);
        }
    }

    private Result load(Connection conn, Source source, List<Vehicle> vehicles, Set<Integer> requested)
            throws SQLException {
        CatalogueInfo.require(conn, "importing a development-only fuel-economy source",
                CatalogueInfo.Kind.DEMO, CatalogueInfo.Kind.TEST);
        Set<Integer> years = new TreeSet<>(requested.isEmpty() ? catalogueYears(conn) : requested);
        if (years.isEmpty()) {
            throw new IllegalStateException("The catalogue has no configurations, so no model years to import; "
                    + "name them with --years");
        }

        Integer existing = existingSource(conn, source);
        int sourceId = existing != null ? existing : insertSource(conn, source);
        Set<Integer> loadedBefore = loadedYears(conn, sourceId);

        List<Integer> loadedNow = new ArrayList<>();
        List<Integer> already = new ArrayList<>();
        List<Integer> withoutRows = new ArrayList<>();
        List<Vehicle> loaded = new ArrayList<>();
        int values = 0;
        for (int year : years) {
            if (loadedBefore.contains(year)) {
                already.add(year);
                continue;
            }
            List<Vehicle> ofYear = vehicles.stream().filter(v -> v.modelYear() == year).toList();
            if (ofYear.isEmpty()) {
                withoutRows.add(year);
                continue;
            }
            insertYear(conn, sourceId, year, source.statusOf(year), source);
            for (Vehicle v : ofYear) {
                values += insertRecord(conn, sourceId, v);
            }
            loadedNow.add(year);
            loaded.addAll(ofYear);
        }
        return new Result(sourceId, existing == null, loadedNow, already, withoutRows, loaded, values,
                approvedDifferences(conn));
    }

    private static Set<Integer> catalogueYears(Connection conn) throws SQLException {
        Set<Integer> years = new TreeSet<>();
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT DISTINCT my.year FROM configurations c "
                     + "JOIN trims t ON t.id = c.trim_id JOIN model_years my ON my.id = t.model_year_id")) {
            while (rs.next()) {
                years.add(rs.getInt(1));
            }
        }
        return years;
    }

    /** The source row of this file, if it was imported before; its recorded provenance must match the manifest. */
    private static Integer existingSource(Connection conn, Source source) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("SELECT id, source_kind, original_url, size_bytes "
                + "FROM fuel_economy_sources WHERE sha256 = ?")) {
            stmt.setString(1, source.sha256());
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                if (!rs.getString("source_kind").equals(source.sourceKind())
                        || !rs.getString("original_url").equals(source.originalUrl())
                        || rs.getLong("size_bytes") != source.sizeBytes()) {
                    throw new IllegalStateException("Source " + rs.getInt("id") + " already holds this file with "
                            + "different provenance than the manifest entry '" + source.key() + "'; source data is "
                            + "permanent, so check the manifest");
                }
                return rs.getInt("id");
            }
        }
    }

    private static int insertSource(Connection conn, Source s) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO fuel_economy_sources (source_kind, "
                + "original_url, archived_url, snapshot_at, retrieved_at, sha256, size_bytes, source_stated_date, "
                + "approved_use, limitations, notes) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id")) {
            stmt.setString(1, s.sourceKind());
            stmt.setString(2, s.originalUrl());
            stmt.setString(3, s.archivedUrl());
            stmt.setTimestamp(4, s.snapshotAt() == null ? null : Timestamp.from(s.snapshotAt()));
            stmt.setTimestamp(5, Timestamp.from(s.retrievedAt()));
            stmt.setString(6, s.sha256());
            stmt.setLong(7, s.sizeBytes());
            stmt.setDate(8, s.sourceStatedDate() == null ? null : Date.valueOf(s.sourceStatedDate()));
            stmt.setString(9, s.approvedUse());
            stmt.setString(10, s.limitations());
            stmt.setString(11, s.notes());
            try (ResultSet rs = stmt.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private static Set<Integer> loadedYears(Connection conn, int sourceId) throws SQLException {
        Set<Integer> years = new TreeSet<>();
        try (PreparedStatement stmt = conn.prepareStatement(
                "SELECT model_year FROM fuel_economy_source_years WHERE source_id = ?")) {
            stmt.setInt(1, sourceId);
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    years.add(rs.getInt(1));
                }
            }
        }
        return years;
    }

    private static void insertYear(Connection conn, int sourceId, int year, YearStatus status, Source source)
            throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO fuel_economy_source_years (source_id, "
                + "model_year, year_status, status_evidence, checked_at) VALUES (?, ?, ?, ?, ?)")) {
            stmt.setInt(1, sourceId);
            stmt.setInt(2, year);
            stmt.setString(3, status.status());
            stmt.setString(4, status.evidence());
            stmt.setTimestamp(5, Timestamp.from(source.yearStatusCheckedAt()));
            stmt.executeUpdate();
        }
    }

    /** One record and its values; returns how many values were written. */
    private static int insertRecord(Connection conn, int sourceId, Vehicle v) throws SQLException {
        int recordId;
        try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO fuel_economy_records (source_id, model_year, "
                + "external_id, mfr_code, model_type_index, make_text, model_text, powertrain, powertrain_evidence, "
                + "drivetrain, transmission, cylinders, value_kind, source_modified_on, raw_row) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'AS_PUBLISHED', ?, ?::jsonb) RETURNING id")) {
            stmt.setInt(1, sourceId);
            stmt.setInt(2, v.modelYear());
            stmt.setString(3, v.externalId());
            stmt.setString(4, v.mfrCode());
            stmt.setString(5, v.modelTypeIndex());
            stmt.setString(6, v.make());
            stmt.setString(7, v.model());
            stmt.setString(8, v.powertrain());
            stmt.setString(9, v.powertrainEvidence());
            stmt.setString(10, v.drivetrain());
            stmt.setString(11, v.transmission());
            if (v.cylinders() == null) {
                stmt.setNull(12, Types.INTEGER);
            } else {
                stmt.setInt(12, v.cylinders());
            }
            stmt.setDate(13, Date.valueOf(v.sourceModifiedOn()));
            stmt.setString(14, json(v.raw()));
            try (ResultSet rs = stmt.executeQuery()) {
                rs.next();
                recordId = rs.getInt(1);
            }
        }
        if (v.values().isEmpty()) {
            return 0;
        }
        try (PreparedStatement stmt = conn.prepareStatement("INSERT INTO fuel_economy_values (record_id, measure, "
                + "cycle, value, source_field, source_unit) VALUES (?, ?, ?, ?, ?, ?)")) {
            for (Value value : v.values()) {
                stmt.setInt(1, recordId);
                stmt.setString(2, value.measure());
                stmt.setString(3, value.cycle());
                stmt.setBigDecimal(4, value.value());
                stmt.setString(5, value.sourceField());
                stmt.setString(6, value.sourceUnit());
                stmt.addBatch();
            }
            stmt.executeBatch();
        }
        return v.values().size();
    }

    private static int approvedDifferences(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT count(*) FROM fuel_economy_differences")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static String json(Map<String, String> row) {
        try {
            return JSON.writeValueAsString(row);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not write the raw row as JSON", e);
        }
    }
}
