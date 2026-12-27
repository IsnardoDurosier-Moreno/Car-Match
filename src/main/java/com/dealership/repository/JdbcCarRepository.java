package com.dealership.repository;

import com.dealership.model.Car;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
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
 * Car ids are the stable public ids ({@code trims.public_id}, e.g. "c001"), the same ids the in-memory
 * repository uses. The internal {@code trims.id} is only used for joins.
 */
public class JdbcCarRepository implements CarRepository {

    /** One row per catalogue entry: the six tables joined back together. */
    private static final String SELECT_CARS = """
            SELECT
                t.public_id,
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
                cs.drivetrain,
                cs.engine_cylinders,
                cs.transmission,
                cs.aftermarket_support,
                mk.discontinued,
                cs.cargo_capacity_lbs,
                cs.seating_capacity
            FROM trims t
            JOIN model_years my ON t.model_year_id = my.id
            JOIN models m       ON my.model_id = m.id
            JOIN makes mk       ON m.make_id = mk.id
            JOIN car_specs cs   ON cs.trim_id = t.id
            JOIN pricing p      ON p.trim_id = t.id
            """;

    // Ordered by public id, the same order as the in-memory repository (see CarRepository.findAll).
    // COLLATE "C" sorts by raw character codes, like Java's String.compareTo; the database's default
    // collation follows language rules that can order dashes, spaces, or mixed case differently.
    private static final String FIND_ALL_SQL = SELECT_CARS + "ORDER BY t.public_id COLLATE \"C\"";

    // The id is a placeholder: "x' OR '1'='1" is just an id that matches nothing, never SQL.
    private static final String FIND_BY_ID_SQL = SELECT_CARS + "WHERE t.public_id = ?";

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
}
