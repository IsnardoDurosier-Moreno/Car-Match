package com.dealership.etl;

import com.dealership.config.CatalogueInfo;
import com.dealership.config.CatalogueInfo.Kind;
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
 * Writes curated cars into the catalogue tables (makes, models, model years, trims, engines, configurations, specs,
 * pricing) with upserts ({@code INSERT ... ON CONFLICT DO UPDATE}), all in
 * one transaction: either every car is written or none is. Loading the same file twice gives the same database.
 * <p>
 * Never touches {@code reliability_score} or {@code aftermarket_support}: a new car gets NULL ("not assessed yet"),
 * and an existing car keeps its published scores, which only an approved assessment can change.
 * <p>
 * Refused, before anything is written, unless the database is a REAL or TEST catalogue ({@link CatalogueInfo}).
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
    // One row per (model year, trim name); several configurations can share it. A changed body style updates it.
    private static final String UPSERT_TRIM = """
            INSERT INTO trims (model_year_id, trim_name, body_style) VALUES (?, ?, ?)
            ON CONFLICT (model_year_id, trim_name) DO UPDATE SET body_style = EXCLUDED.body_style
            RETURNING id""";
    // Only for a known engine; an unknown engine is NULL in configurations, never a row here.
    private static final String UPSERT_ENGINE = """
            INSERT INTO engines (builder, engine_code) VALUES (?, ?)
            ON CONFLICT (builder, engine_code) DO UPDATE SET builder = EXCLUDED.builder
            RETURNING id""";
    private static final String UPSERT_CONFIGURATION = """
            INSERT INTO configurations (trim_id, public_id, engine_id, transmission, transmission_code, drivetrain,
                                        nhtsa_recalls_model, nhtsa_complaints_model, curation_sources, curated_as_of)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (public_id) DO UPDATE
              SET trim_id = EXCLUDED.trim_id, engine_id = EXCLUDED.engine_id,
                  transmission = EXCLUDED.transmission, transmission_code = EXCLUDED.transmission_code,
                  drivetrain = EXCLUDED.drivetrain, nhtsa_recalls_model = EXCLUDED.nhtsa_recalls_model,
                  nhtsa_complaints_model = EXCLUDED.nhtsa_complaints_model,
                  curation_sources = EXCLUDED.curation_sources, curated_as_of = EXCLUDED.curated_as_of
            RETURNING id, (xmax = 0) AS inserted""";
    private static final String UPSERT_SPECS = """
            INSERT INTO car_specs (configuration_id, horsepower, mpg_city, mpg_highway, engine_cylinders,
                                   seating_capacity, cargo_capacity_lbs, towing_capacity_lbs)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (configuration_id) DO UPDATE
              SET horsepower = EXCLUDED.horsepower, mpg_city = EXCLUDED.mpg_city,
                  mpg_highway = EXCLUDED.mpg_highway, engine_cylinders = EXCLUDED.engine_cylinders,
                  seating_capacity = EXCLUDED.seating_capacity, cargo_capacity_lbs = EXCLUDED.cargo_capacity_lbs,
                  towing_capacity_lbs = EXCLUDED.towing_capacity_lbs""";
    private static final String UPSERT_PRICING = """
            INSERT INTO pricing (configuration_id, msrp, used_market_value) VALUES (?, ?, ?)
            ON CONFLICT (configuration_id) DO UPDATE
              SET msrp = EXCLUDED.msrp, used_market_value = EXCLUDED.used_market_value""";

    private final DataSource dataSource;

    public CatalogueLoader(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public LoadResult load(List<CuratedCar> cars) {
        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);              // start a transaction: nothing is visible until commit()
            try {
                // Real data goes into the real catalogue (or a test database), never into the demo fixtures.
                Kind kind = CatalogueInfo.require(conn, "loading the curated catalogue", Kind.REAL, Kind.TEST);
                if (kind == Kind.REAL) {
                    refuseUnsourcedMpg(cars);
                }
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
                SELECT c.public_id, cs.reliability_score IS NULL AS no_reliability,
                       cs.aftermarket_support IS NULL AS no_aftermarket
                FROM configurations c JOIN car_specs cs ON cs.configuration_id = c.id
                WHERE cs.reliability_score IS NULL OR cs.aftermarket_support IS NULL
                ORDER BY c.public_id COLLATE "C"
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

    /**
     * REAL catalogue MPG must come from a selected, OWNER-approved fuel-economy record (V5), never from the curated
     * file. Refused before anything is written; the database refuses it too (fuel_economy_problems).
     */
    private static void refuseUnsourcedMpg(List<CuratedCar> cars) {
        List<String> withMpg = cars.stream().filter(car -> car.mpgCity() != null || car.mpgHighway() != null)
                .map(CuratedCar::id).toList();
        if (!withMpg.isEmpty()) {
            throw new IllegalArgumentException("REAL catalogue MPG needs a linked, approved fuel-economy record; "
                    + "leave mpg_city and mpg_highway empty for: " + String.join(", ", withMpg));
        }
    }

    /** Writes one car (one configuration); true if the configuration is new. */
    private boolean loadOne(Connection conn, CuratedCar car) throws SQLException {
        int makeId = returningId(conn, UPSERT_MAKE, car.make(), car.makeDiscontinuedYear() != null,
                car.makeDiscontinuedYear());
        int modelId = returningId(conn, UPSERT_MODEL, makeId, car.model());
        int modelYearId = returningId(conn, UPSERT_MODEL_YEAR, modelId, car.year());
        int trimId = returningId(conn, UPSERT_TRIM, modelYearId, car.trim(), car.bodyStyle().name());
        Integer engineId = car.hasKnownEngine()
                ? returningId(conn, UPSERT_ENGINE, car.engineBuilder(), car.engineCode())
                : null;

        int configurationId;
        boolean inserted;
        try (PreparedStatement stmt = conn.prepareStatement(UPSERT_CONFIGURATION)) {
            stmt.setInt(1, trimId);
            stmt.setString(2, car.id());
            if (engineId == null) {
                stmt.setNull(3, Types.INTEGER);
            } else {
                stmt.setInt(3, engineId);
            }
            stmt.setString(4, car.transmission().name());
            stmt.setString(5, car.transmissionCode());
            stmt.setString(6, car.drivetrain().name());
            stmt.setString(7, car.nhtsaRecallsModel());
            stmt.setString(8, car.nhtsaComplaintsModel());
            stmt.setString(9, car.sources());
            stmt.setDate(10, Date.valueOf(car.asOf()));
            try (ResultSet rs = stmt.executeQuery()) {
                rs.next();
                configurationId = rs.getInt("id");
                inserted = rs.getBoolean("inserted");
            }
        }

        try (PreparedStatement stmt = conn.prepareStatement(UPSERT_SPECS)) {
            stmt.setInt(1, configurationId);
            stmt.setInt(2, car.horsepower());
            stmt.setObject(3, car.mpgCity(), Types.INTEGER);       // NULL stays NULL (not assessed)
            stmt.setObject(4, car.mpgHighway(), Types.INTEGER);
            stmt.setInt(5, car.engineCylinders());
            stmt.setInt(6, car.seatingCapacity());
            stmt.setInt(7, car.cargoCapacityLbs());
            if (car.towingCapacityLbs() == null) {
                stmt.setNull(8, Types.INTEGER);
            } else {
                stmt.setInt(8, car.towingCapacityLbs());
            }
            stmt.executeUpdate();
        }
        try (PreparedStatement stmt = conn.prepareStatement(UPSERT_PRICING)) {
            stmt.setInt(1, configurationId);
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
