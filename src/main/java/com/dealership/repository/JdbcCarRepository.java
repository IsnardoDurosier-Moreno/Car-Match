package com.dealership.repository;

import com.dealership.model.Car;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.UserPreferences;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Reads catalogue entries from PostgreSQL with plain JDBC. See ARCHITECTURE.md, "JDBC walkthrough".
 * <p>
 * Each method follows the same steps:
 * <ol>
 *   <li>borrow a {@link Connection} from the {@link DataSource} (a HikariCP pool in production);</li>
 *   <li>prepare the SQL; values go in through {@code ?} placeholders, never by string concatenation;</li>
 *   <li>execute it and walk the {@link ResultSet} row by row, turning each row into a {@link Car}
 *       with {@link CarRowMapper};</li>
 *   <li>close everything. try-with-resources closes in reverse order even if an exception is thrown,
 *       and closing a pooled connection returns it to the pool instead of disconnecting.</li>
 * </ol>
 * A {@link SQLException} is wrapped in {@link RepositoryException}, so callers don't depend on JDBC types.
 * <p>
 * Car ids are the stable public ids ({@code configurations.public_id}, e.g. "c001"), the same ids the in-memory
 * repository uses. The internal {@code configurations.id} is only used for joins.
 */
public class JdbcCarRepository implements CarRepository {

    /**
     * One row per catalogue entry, a configuration (one powertrain of one trim), with its trim, model year, model,
     * make, specs and pricing joined back on. The engine isn't part of a Car yet, so engines is not joined.
     * <p>
     * Fuel economy (V5): the selected, approved mapping's record gives the powertrain, its source and model-year
     * status give the provenance, and its GASOLINE_MPG/COMBINED value is EPA's official combined MPG, taken only for
     * GASOLINE and CONVENTIONAL_HYBRID records (a PHEV's gasoline-mode figure is never its MPG). fe_problems is
     * {@code fuel_economy_problems(c.id)}, the database's own consistency check: a row with any problem is refused
     * by {@link CarRowMapper}, never scored.
     */
    private static final String SELECT_CARS = """
            SELECT
                c.public_id,
                mk.name AS make_name,
                m.name AS model_name,
                t.trim_name,
                my.year,
                t.body_style,
                p.msrp,
                p.used_market_value,
                cs.horsepower,
                cs.mpg_city,
                cs.mpg_highway,
                cs.reliability_score,
                c.drivetrain,
                cs.engine_cylinders,
                c.transmission,
                cs.aftermarket_support,
                mk.discontinued,
                cs.cargo_capacity_lbs,
                cs.seating_capacity,
                fr.powertrain AS fe_powertrain,
                CASE WHEN fr.powertrain IN ('GASOLINE', 'CONVENTIONAL_HYBRID') THEN fvc.value END
                    AS mpg_combined_official,
                fs.source_kind AS fe_source_kind,
                fr.value_kind AS fe_value_kind,
                fy.year_status AS fe_year_status,
                fs.source_stated_date AS fe_source_stated_date,
                fs.retrieved_at AS fe_retrieved_at,
                fs.snapshot_at AS fe_snapshot_at,
                array_to_string(fuel_economy_problems(c.id), '; ') AS fe_problems,
                cs.reliability_assessment_id,
                rel.band AS reliability_band,
            """ + shopperNotes("cs.reliability_assessment_id") + """
                    AS reliability_notes,
                cs.aftermarket_assessment_id,
                aft.band AS aftermarket_band,
            """ + shopperNotes("cs.aftermarket_assessment_id") + """
                    AS aftermarket_notes
            FROM configurations c
            JOIN trims t        ON c.trim_id = t.id
            JOIN model_years my ON t.model_year_id = my.id
            JOIN models m       ON my.model_id = m.id
            JOIN makes mk       ON m.make_id = mk.id
            JOIN car_specs cs   ON cs.configuration_id = c.id
            JOIN pricing p      ON p.configuration_id = c.id
            LEFT JOIN fuel_economy_mappings fm     ON fm.id = cs.fuel_economy_mapping_id
            LEFT JOIN fuel_economy_records fr      ON fr.id = fm.record_id
            LEFT JOIN fuel_economy_sources fs      ON fs.id = fr.source_id
            LEFT JOIN fuel_economy_source_years fy ON fy.source_id = fr.source_id AND fy.model_year = fr.model_year
            LEFT JOIN fuel_economy_values fvc      ON fvc.record_id = fr.id AND fvc.measure = 'GASOLINE_MPG'
                                                  AND fvc.cycle = 'COMBINED'
            LEFT JOIN assessments rel              ON rel.id = cs.reliability_assessment_id
            LEFT JOIN assessments aft              ON aft.id = cs.aftermarket_assessment_id
            """;

    /**
     * The shopper notes of the published assessment in {@code assessmentColumn}, as a text array in a fixed order:
     * the areas' or categories' notes in rubric order ({@code assessment_areas}), then the "worth knowing" body, rust
     * and paint notes in the order they were written. An empty array when there are none; NULL without an assessment.
     */
    private static String shopperNotes(String assessmentColumn) {
        return """
                    CASE WHEN %1$s IS NOT NULL THEN ARRAY(
                        SELECT n.note FROM (
                            SELECT ra.shopper_note AS note, 1 AS part,
                                   array_position(assessment_areas(ra.dimension), ra.area::text) AS position
                            FROM research_areas ra
                            WHERE ra.assessment_id = %1$s AND ra.shopper_note IS NOT NULL
                            UNION ALL
                            SELECT an.note, 2, an.id FROM assessment_notes an WHERE an.assessment_id = %1$s
                        ) n ORDER BY n.part, n.position) END
                """.formatted(assessmentColumn);
    }

    // Ordered by public id, the same order as the in-memory repository (see CarRepository.findAll).
    // COLLATE "C" sorts by raw character codes, like Java's String.compareTo; the database's default
    // collation follows language rules that can order dashes, spaces, or mixed case differently.
    private static final String ORDER_BY_ID = "ORDER BY c.public_id COLLATE \"C\"";
    private static final String FIND_ALL_SQL = SELECT_CARS + ORDER_BY_ID;

    // The price the budget applies to, matching Car.getEffectivePrice: MSRP for a new model year, used
    // value otherwise. "New" means year >= currentYear, the same rule as Car.isNewModelYear.
    private static final String EFFECTIVE_PRICE =
            "(CASE WHEN my.year >= ? THEN p.msrp ELSE p.used_market_value END)";

    // The id is a placeholder: "x' OR '1'='1" is just an id that matches nothing, never SQL.
    private static final String FIND_BY_ID_SQL = SELECT_CARS + "WHERE c.public_id = ?";

    private final DataSource dataSource;
    private final CarRowMapper rowMapper;

    public JdbcCarRepository(DataSource dataSource) {
        this(dataSource, new CarRowMapper());
    }

    public JdbcCarRepository(DataSource dataSource, CarRowMapper rowMapper) {
        this.dataSource = dataSource;
        this.rowMapper = rowMapper;
    }

    @Override
    public List<Car> findAll() {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(FIND_ALL_SQL);
             ResultSet rs = stmt.executeQuery()) {
            List<Car> cars = new ArrayList<>();
            while (rs.next()) {                 // moves to the next row; false after the last one
                cars.add(rowMapper.mapRow(rs));
            }
            return cars;
        } catch (SQLException e) {
            throw new RepositoryException("Failed to load cars", e);
        }
    }

    @Override
    public Optional<Car> findById(String id) {
        if (id == null || id.isBlank()) {
            return Optional.empty();            // no car has a blank id; skip the round trip
        }
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(FIND_BY_ID_SQL)) {
            stmt.setString(1, id);              // parameter 1 = the first ?; sent separately from the SQL text
            try (ResultSet rs = stmt.executeQuery()) {
                return rs.next() ? Optional.of(rowMapper.mapRow(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new RepositoryException("Failed to find car by id: " + id, e);
        }
    }

    /**
     * The hard requirements as a SQL WHERE clause, so only matching rows leave the database.
     * Must accept exactly the cars CarFilter accepts (SqlFilterParityTest checks this rule by rule).
     */
    @Override
    public List<Car> findMatching(UserPreferences prefs, int currentYear) {
        return query(buildMatchingQuery(prefs, currentYear), "Failed to find matching cars");
    }

    /** Every other requirement in SQL, with MPG unknown instead of the minimum (CarFilter.excludedForUnverifiedMpg). */
    @Override
    public List<Car> findUnverifiedMpg(UserPreferences prefs, int currentYear) {
        if (prefs.getRequiredMinMpg() == null) {
            return List.of();
        }
        return query(buildMatchingQuery(prefs, currentYear, true), "Failed to find cars with unverified MPG");
    }

    private List<Car> query(MatchingQuery query, String failure) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(query.sql())) {
            for (int i = 0; i < query.params().size(); i++) {
                bind(conn, stmt, i + 1, query.params().get(i));
            }
            try (ResultSet rs = stmt.executeQuery()) {
                List<Car> cars = new ArrayList<>();
                while (rs.next()) {
                    cars.add(rowMapper.mapRow(rs));
                }
                return cars;
            }
        } catch (SQLException e) {
            throw new RepositoryException(failure, e);
        }
    }

    /** SQL text with only {@code ?} placeholders, plus the values for them in order. */
    record MatchingQuery(String sql, List<Object> params) {}

    /**
     * Builds the query. Each requirement the user set adds one condition and its values; requirements
     * left empty add nothing. Values never go into the SQL text, only into {@code params}, so the text
     * is the same for every user who sets the same requirements.
     */
    static MatchingQuery buildMatchingQuery(UserPreferences prefs, int currentYear) {
        return buildMatchingQuery(prefs, currentYear, false);
    }

    /**
     * @param unverifiedMpg instead of the minimum-MPG condition, select the cars whose MPG is unknown (and that meet
     *                      every other requirement); only used when a minimum MPG is required
     */
    static MatchingQuery buildMatchingQuery(UserPreferences prefs, int currentYear, boolean unverifiedMpg) {
        List<String> conditions = new ArrayList<>();
        List<Object> params = new ArrayList<>();

        // Budget: the maximum always applies; the required minimum only if set. Same rule as CarFilter.
        conditions.add(EFFECTIVE_PRICE + " <= ?");
        params.add(currentYear);
        params.add(prefs.getBudgetMax());
        if (prefs.getRequiredBudgetMin() != null) {
            conditions.add(EFFECTIVE_PRICE + " >= ?");
            params.add(currentYear);
            params.add(prefs.getRequiredBudgetMin());
        }

        // An empty set means "any", so it adds no condition. A list becomes one array parameter:
        // "= ANY(?)" is true when the column equals any element, like Set.contains.
        if (!prefs.getVehicleTypes().isEmpty()) {
            conditions.add("t.body_style = ANY(?)");
            params.add(names(prefs.getVehicleTypes()));
        }

        conditions.add("cs.seating_capacity >= ?");
        params.add(prefs.getMinPassengers());

        // Both columns are INTEGER, so "/ 2" drops the fraction like Car.getMpgAverage. Because the
        // threshold is a whole number, dropping it never changes the answer (36.5 >= t exactly when 36 >= t),
        // but the SQL mirrors Java anyway so the two read the same. Unknown MPG never meets a minimum: NULL >= ? is
        // not true either, but the rule is written out so it can't depend on that.
        if (prefs.getRequiredMinMpg() != null) {
            if (unverifiedMpg) {
                conditions.add("cs.mpg_city IS NULL");
            } else {
                conditions.add("cs.mpg_city IS NOT NULL AND cs.mpg_highway IS NOT NULL "
                        + "AND (cs.mpg_city + cs.mpg_highway) / 2 >= ?");
                params.add(prefs.getRequiredMinMpg());
            }
        }
        if (prefs.getRequiredMinHorsepower() != null) {
            conditions.add("cs.horsepower >= ?");
            params.add(prefs.getRequiredMinHorsepower());
        }
        if (prefs.getRequiredMaxHorsepower() != null) {
            conditions.add("cs.horsepower <= ?");
            params.add(prefs.getRequiredMaxHorsepower());
        }
        if (!prefs.getRequiredDrivetrains().isEmpty()) {
            conditions.add("c.drivetrain = ANY(?)");
            params.add(names(prefs.getRequiredDrivetrains()));
        }
        if (!prefs.getRequiredTransmissions().isEmpty()) {
            conditions.add("c.transmission = ANY(?)");
            params.add(names(prefs.getRequiredTransmissions()));
        }

        if (prefs.getCondition() == VehicleCondition.NEW) {
            conditions.add("my.year >= ?");
            params.add(currentYear);
        } else if (prefs.getCondition() == VehicleCondition.USED) {
            conditions.add("my.year < ?");
            params.add(currentYear);
        }

        String sql = SELECT_CARS + "WHERE " + String.join("\n  AND ", conditions) + "\n" + ORDER_BY_ID;
        return new MatchingQuery(sql, List.copyOf(params));
    }

    /** Enum names, sorted so the parameter is the same for the same set. */
    private static String[] names(Collection<? extends Enum<?>> values) {
        return values.stream().map(Enum::name).sorted().toArray(String[]::new);
    }

    /** Sets one placeholder, picking the JDBC setter for the value's type. */
    private static void bind(Connection conn, PreparedStatement stmt, int index, Object value) throws SQLException {
        if (value instanceof Integer number) {
            stmt.setInt(index, number);
        } else if (value instanceof BigDecimal amount) {
            stmt.setBigDecimal(index, amount);
        } else if (value instanceof String[] items) {
            stmt.setArray(index, conn.createArrayOf("text", items)); // a PostgreSQL text[] array
        } else {
            throw new IllegalArgumentException("Unsupported parameter type: " + value.getClass());
        }
    }
}
