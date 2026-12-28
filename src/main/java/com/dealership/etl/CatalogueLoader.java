package com.dealership.etl;

import com.dealership.repository.RepositoryException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;

/**
 * Writes curated cars into the six catalogue tables with upserts ({@code INSERT ... ON CONFLICT DO UPDATE}), all in
 * one transaction: either every car is written or none is. Loading the same file twice gives the same database.
 * <p>
 * Never touches {@code reliability_score} or {@code aftermarket_support}: a new car gets NULL ("not assessed yet"),
 * and an existing car keeps its published scores, which only an approved assessment can change.
 */
public class CatalogueLoader {

    /** How many cars were new, and how many already existed and were updated. */
    public record LoadResult(int inserted, int updated) {}

    // "RETURNING id" gives the row's id whether it was inserted or updated. In PostgreSQL, xmax = 0 means the row
    // version was created by an INSERT (an UPDATE sets xmax), so it tells new rows from updated ones.
    private static final String UPSERT_MAKE = """
            INSERT INTO makes (name, discontinued, discontinued_year) VALUES (?, ?, ?)
            ON CONFLICT (name) DO UPDATE
              SET discontinued = EXCLUDED.discontinued, discontinued_year = EXCLUDED.discontinued_year
            RETURNING id""";
    private static final String UPSERT_MODEL = """
            INSERT INTO models (make_id, name) VALUES (?, ?)
            ON CONFLICT (make_id, name) DO UPDATE SET name = EXCLUDED.name
            RETURNING id""";
    private static final String UPSERT_MODEL_YEAR = """
            INSERT INTO model_years (model_id, year) VALUES (?, ?)
            ON CONFLICT (model_id, year) DO UPDATE SET year = EXCLUDED.year
            RETURNING id""";
    private static final String UPSERT_TRIM = """
            INSERT INTO trims (model_year_id, public_id, trim_name, body_style,
                               nhtsa_recalls_model, nhtsa_complaints_model, curation_sources, curated_as_of)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (public_id) DO UPDATE
              SET model_year_id = EXCLUDED.model_year_id, trim_name = EXCLUDED.trim_name,
                  body_style = EXCLUDED.body_style, nhtsa_recalls_model = EXCLUDED.nhtsa_recalls_model,
                  nhtsa_complaints_model = EXCLUDED.nhtsa_complaints_model,
                  curation_sources = EXCLUDED.curation_sources, curated_as_of = EXCLUDED.curated_as_of
            RETURNING id, (xmax = 0) AS inserted""";
    private static final String UPSERT_SPECS = """
            INSERT INTO car_specs (trim_id, horsepower, mpg_city, mpg_highway, drivetrain, engine_cylinders,
                                   transmission, seating_capacity, cargo_capacity_lbs, towing_capacity_lbs)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (trim_id) DO UPDATE
              SET horsepower = EXCLUDED.horsepower, mpg_city = EXCLUDED.mpg_city,
                  mpg_highway = EXCLUDED.mpg_highway, drivetrain = EXCLUDED.drivetrain,
                  engine_cylinders = EXCLUDED.engine_cylinders, transmission = EXCLUDED.transmission,
                  seating_capacity = EXCLUDED.seating_capacity, cargo_capacity_lbs = EXCLUDED.cargo_capacity_lbs,
                  towing_capacity_lbs = EXCLUDED.towing_capacity_lbs""";
    private static final String UPSERT_PRICING = """
            INSERT INTO pricing (trim_id, msrp, used_market_value) VALUES (?, ?, ?)
            ON CONFLICT (trim_id) DO UPDATE
              SET msrp = EXCLUDED.msrp, used_market_value = EXCLUDED.used_market_value""";

    private final DataSource dataSource;

    public CatalogueLoader(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public LoadResult load(List<CuratedCar> cars) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);              // start a transaction: nothing is visible until commit()
            try {
                int inserted = 0;
                for (CuratedCar car : cars) {
                    if (loadOne(conn, car)) {
                        inserted++;
                    }
                }
                conn.commit();
                return new LoadResult(inserted, cars.size() - inserted);
            } catch (SQLException | RuntimeException e) {
                conn.rollback();                    // undo every car written so far
                throw e;
            }
        } catch (SQLException e) {
            throw new RepositoryException("Failed to load the curated catalogue (nothing was written)", e);
        }
    }

    /** Public ids of cars with no published reliability or aftermarket score yet, in id order. */
    public List<String> unassessedIds() {
        String sql = """
                SELECT t.public_id, cs.reliability_score IS NULL AS no_reliability,
                       cs.aftermarket_support IS NULL AS no_aftermarket
                FROM trims t JOIN car_specs cs ON cs.trim_id = t.id
                WHERE cs.reliability_score IS NULL OR cs.aftermarket_support IS NULL
                ORDER BY t.public_id COLLATE "C"
                """;
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {
            List<String> ids = new java.util.ArrayList<>();
            while (rs.next()) {
                ids.add(rs.getString("public_id") + " (not assessed: "
                        + (rs.getBoolean("no_reliability") ? "reliability" : "")
                        + (rs.getBoolean("no_reliability") && rs.getBoolean("no_aftermarket") ? ", " : "")
                        + (rs.getBoolean("no_aftermarket") ? "aftermarket support" : "") + ")");
            }
            return ids;
        } catch (SQLException e) {
            throw new RepositoryException("Failed to list unassessed cars", e);
        }
    }

    /** Writes one car; true if its trim is new. */
    private boolean loadOne(Connection conn, CuratedCar car) throws SQLException {
        int makeId = returningId(conn, UPSERT_MAKE, car.make(), car.makeDiscontinuedYear() != null,
                car.makeDiscontinuedYear());
        int modelId = returningId(conn, UPSERT_MODEL, makeId, car.model());
        int modelYearId = returningId(conn, UPSERT_MODEL_YEAR, modelId, car.year());

        int trimId;
        boolean inserted;
        try (PreparedStatement stmt = conn.prepareStatement(UPSERT_TRIM)) {
            stmt.setInt(1, modelYearId);
            stmt.setString(2, car.id());
            stmt.setString(3, car.trim());
            stmt.setString(4, car.bodyStyle().name());
            stmt.setString(5, car.nhtsaRecallsModel());
            stmt.setString(6, car.nhtsaComplaintsModel());
            stmt.setString(7, car.sources());
            stmt.setDate(8, Date.valueOf(car.asOf()));
            try (ResultSet rs = stmt.executeQuery()) {
                rs.next();
                trimId = rs.getInt("id");
                inserted = rs.getBoolean("inserted");
            }
        }

        try (PreparedStatement stmt = conn.prepareStatement(UPSERT_SPECS)) {
            stmt.setInt(1, trimId);
            stmt.setInt(2, car.horsepower());
            stmt.setInt(3, car.mpgCity());
            stmt.setInt(4, car.mpgHighway());
            stmt.setString(5, car.drivetrain().name());
            stmt.setInt(6, car.engineCylinders());
            stmt.setString(7, car.transmission().name());
            stmt.setInt(8, car.seatingCapacity());
            stmt.setInt(9, car.cargoCapacityLbs());
            if (car.towingCapacityLbs() == null) {
                stmt.setNull(10, Types.INTEGER);
            } else {
                stmt.setInt(10, car.towingCapacityLbs());
            }
            stmt.executeUpdate();
        }
        try (PreparedStatement stmt = conn.prepareStatement(UPSERT_PRICING)) {
            stmt.setInt(1, trimId);
            stmt.setBigDecimal(2, car.msrp());
            stmt.setBigDecimal(3, car.usedMarketValue());
            stmt.executeUpdate();
        }
        return inserted;
    }

    /** Runs an upsert with the given values and returns the id from its RETURNING clause. */
    private static int returningId(Connection conn, String sql, Object... values) throws SQLException {
        try (PreparedStatement stmt = conn.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                stmt.setObject(i + 1, values[i]);   // setObject: Integer, String, Boolean, or null
            }
            try (ResultSet rs = stmt.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }
}
