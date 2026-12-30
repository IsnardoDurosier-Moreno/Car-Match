package com.dealership.etl;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The research side of mappings: list the records that could describe one configuration, and propose one link.
 * <ul>
 *   <li>{@link #candidates} is a search aid for a person. It lists records of the configuration's model year and marks
 *       where a stated fact conflicts or a NULL will need a written resolution. The optional text filter searches
 *       make and model as the source spells them; names never decide or justify a mapping (owner, 2026-12-30). The
 *       authority at approval is the database's {@code fuel_economy_mapping_fact_problems}, not this list.</li>
 *   <li>{@link #propose} records one PROPOSED mapping, written by a named OWNER or RESEARCHER with the trim-coverage
 *       and engine notes, in one transaction. Nothing is ever proposed automatically, and only the OWNER approves,
 *       in psql ({@code approve_fuel_economy_mapping}; see README).</li>
 * </ul>
 */
public class FuelEconomyMappingResearch {

    private final DataSource dataSource;

    public FuelEconomyMappingResearch(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    /** A configuration's facts, as the mapping checks read them. Nullable: transmissionCode, cylinders, claim. */
    public record Configuration(int id, String publicId, int modelYear, String make, String model, String trim,
                                String drivetrain, String transmission, String transmissionCode, Integer cylinders,
                                String powertrainClaim) {
    }

    /**
     * One record that could describe the configuration. {@code conflicts}: stated facts that disagree (approval would
     * be refused). {@code resolutions}: NULL facts that a proposal must resolve in writing. {@code gears} comes from the
     * source's transmission text and is shown only.
     */
    public record Candidate(int recordId, int sourceId, String sourceKind, String yearStatus, String externalId,
                            String make, String model, String powertrain, String drivetrain, String transmission,
                            String trany, Integer gears, Integer cylinders, String displacement, String engineText,
                            String combined, boolean suspended, List<String> conflicts, List<String> resolutions) {
    }

    /** The candidates shown, and how many matched before the limit. */
    public record Candidates(Configuration configuration, List<Candidate> shown, int matched, int hiddenConflicts) {
    }

    /** @throws IllegalStateException if there is no configuration with this public id */
    public Configuration configuration(String publicId) {
        try (Connection conn = dataSource.getConnection()) {
            return configuration(conn, publicId);
        } catch (SQLException e) {
            throw refused(e);
        }
    }

    /**
     * @param search       text to look for in make or model (case-insensitive), or null for all
     * @param includeConflicts also list records whose stated facts conflict
     * @param limit        the most candidates to list
     */
    public Candidates candidates(String publicId, String search, boolean includeConflicts, int limit) {
        try (Connection conn = dataSource.getConnection()) {
            Configuration c = configuration(conn, publicId);
            List<Candidate> all = new ArrayList<>();
            try (PreparedStatement stmt = conn.prepareStatement("""
                    SELECT fr.id, fr.source_id, s.source_kind, y.year_status, fr.external_id, fr.make_text,
                           fr.model_text, fr.powertrain, fr.drivetrain, fr.transmission, fr.raw_row->>'trany',
                           fr.cylinders, fr.raw_row->>'displ', fr.raw_row->>'eng_dscr',
                           (SELECT v.value::text || ' ' || v.source_unit FROM fuel_economy_values v
                             WHERE v.record_id = fr.id AND v.cycle = 'COMBINED'
                               AND v.measure IN ('GASOLINE_MPG', 'ELECTRIC_MPGE')
                             ORDER BY v.measure DESC LIMIT 1),
                           EXISTS (SELECT 1 FROM fuel_economy_suspensions su WHERE su.lifted_at IS NULL
                                     AND (su.record_id = fr.id OR su.source_id = fr.source_id))
                    FROM fuel_economy_records fr
                    JOIN fuel_economy_sources s ON s.id = fr.source_id
                    JOIN fuel_economy_source_years y ON y.source_id = fr.source_id AND y.model_year = fr.model_year
                    WHERE fr.model_year = ?
                      AND (?::text IS NULL OR (fr.make_text || ' ' || fr.model_text) ILIKE ? ESCAPE '\\')
                    ORDER BY fr.make_text, fr.model_text, fr.id""")) {
                stmt.setInt(1, c.modelYear());
                stmt.setString(2, search);
                stmt.setString(3, search == null ? null : "%" + escapeLike(search) + "%");
                try (ResultSet rs = stmt.executeQuery()) {
                    while (rs.next()) {
                        all.add(candidate(c, rs));
                    }
                }
            }
            List<Candidate> matching = all.stream()
                    .filter(x -> includeConflicts || x.conflicts().isEmpty()).toList();
            return new Candidates(c, matching.stream().limit(Math.max(limit, 0)).toList(), matching.size(),
                    all.size() - matching.size());
        } catch (SQLException e) {
            throw refused(e);
        }
    }

    /**
     * Records a PROPOSED mapping and returns its id. The database checks the actor (OWNER or RESEARCHER, with a name)
     * and the notes; the facts are checked when the OWNER approves.
     *
     * @param drivetrainResolution   required when the record's drivetrain is NULL, otherwise null
     * @param transmissionResolution required when the record's transmission is NULL, otherwise null
     * @throws IllegalStateException if the database refuses (nothing is written)
     */
    public int propose(String publicId, int recordId, String actorRole, String actorName, String trimCoverage,
                       String engine, String drivetrainResolution, String transmissionResolution) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try {
                Configuration c = configuration(conn, publicId);
                try (PreparedStatement act = conn.prepareStatement("SELECT assessment_act_as(?, ?, ?)")) {
                    act.setString(1, actorRole);
                    act.setString(2, actorName);
                    act.setString(3, "proposing fuel-economy record " + recordId + " for " + publicId);
                    act.execute();
                }
                int id;
                try (PreparedStatement stmt = conn.prepareStatement(
                        "SELECT propose_fuel_economy_mapping(?, ?, ?, ?, ?, ?)")) {
                    stmt.setInt(1, c.id());
                    stmt.setInt(2, recordId);
                    stmt.setString(3, trimCoverage);
                    stmt.setString(4, engine);
                    stmt.setString(5, drivetrainResolution);
                    stmt.setString(6, transmissionResolution);
                    try (ResultSet rs = stmt.executeQuery()) {
                        rs.next();
                        id = rs.getInt(1);
                    }
                }
                conn.commit();
                return id;
            } catch (SQLException | RuntimeException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw refused(e);
        }
    }

    private static Configuration configuration(Connection conn, String publicId) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement("""
                SELECT c.id, c.public_id, my.year, mk.name, m.name, t.trim_name, c.drivetrain, c.transmission,
                       c.transmission_code, cs.engine_cylinders, c.powertrain_claim
                FROM configurations c
                JOIN trims t ON t.id = c.trim_id
                JOIN model_years my ON my.id = t.model_year_id
                JOIN models m ON m.id = my.model_id
                JOIN makes mk ON mk.id = m.make_id
                LEFT JOIN car_specs cs ON cs.configuration_id = c.id
                WHERE c.public_id = ?""")) {
            stmt.setString(1, publicId);
            try (ResultSet rs = stmt.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("No configuration with public id " + publicId);
                }
                return new Configuration(rs.getInt(1), rs.getString(2), rs.getInt(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9),
                        rs.getObject(10, Integer.class), rs.getString(11));
            }
        }
    }

    private static Candidate candidate(Configuration c, ResultSet rs) throws SQLException {
        String powertrain = rs.getString(8);
        String drivetrain = rs.getString(9);
        String transmission = rs.getString(10);
        String trany = Objects.requireNonNullElse(rs.getString(11), "");
        Integer cylinders = rs.getObject(12, Integer.class);
        List<String> conflicts = new ArrayList<>();
        List<String> resolutions = new ArrayList<>();
        if (powertrain == null) {
            conflicts.add("unclassified powertrain");
        } else if (c.powertrainClaim() != null && !powertrain.equals(c.powertrainClaim())) {
            conflicts.add("powertrain " + powertrain + " vs claim " + c.powertrainClaim());
        }
        compare("drivetrain", drivetrain, c.drivetrain(), conflicts, resolutions);
        compare("transmission", transmission, c.transmission(), conflicts, resolutions);
        if (cylinders != null && c.cylinders() != null && !cylinders.equals(c.cylinders())) {
            conflicts.add("cylinders " + cylinders + " vs " + c.cylinders());
        }
        return new Candidate(rs.getInt(1), rs.getInt(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getString(7), powertrain, drivetrain, transmission, trany,
                FuelEconomyGovVehicles.gears(trany), cylinders, rs.getString(13), rs.getString(14), rs.getString(15),
                rs.getBoolean(16), List.copyOf(conflicts), List.copyOf(resolutions));
    }

    private static void compare(String fact, String record, String configuration, List<String> conflicts,
                                List<String> resolutions) {
        if (record == null) {
            resolutions.add(fact);
        } else if (!record.equals(configuration)) {
            conflicts.add(fact + " " + record + " vs " + configuration);
        }
    }

    /** The search text as a literal: LIKE's wildcards and the escape character lose their meaning. */
    static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static IllegalStateException refused(SQLException e) {
        return new IllegalStateException(Objects.requireNonNullElse(e.getMessage(), e.toString()), e);
    }
}
