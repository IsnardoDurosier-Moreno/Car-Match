package com.dealership.repository;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.FuelEconomyProvenance;
import com.dealership.model.Powertrain;
import com.dealership.model.ShopperAssessment;
import com.dealership.model.Transmission;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.function.BiFunction;

public class CarRowMapper {

    /**
     * One car from a {@link JdbcCarRepository} row.
     *
     * @throws RepositoryException if the database's own fuel-economy check ({@code fuel_economy_problems}) reports a
     *                             problem for the row, for example REAL catalogue MPG without an approved source
     *                             record. The database refuses to store such a row, so this means its guards were
     *                             bypassed; the car is refused rather than scored.
     */
    public Car mapRow(ResultSet rs) throws SQLException {
        String publicId = rs.getString("public_id");
        String problems = rs.getString("fe_problems");
        if (problems != null && !problems.isEmpty()) {
            throw new RepositoryException("Refusing to read car " + publicId + ": its fuel economy fails the "
                    + "database's check (" + problems + ")", null);
        }
        String powertrain = rs.getString("fe_powertrain");
        return new Car(
                publicId,
                rs.getString("make_name"),
                rs.getString("model_name"),
                rs.getString("trim_name"),
                rs.getInt("year"),
                BodyStyle.valueOf(rs.getString("body_style")),
                rs.getBigDecimal("msrp"),
                rs.getBigDecimal("used_market_value"),
                rs.getInt("horsepower"),
                rs.getObject("mpg_city", Integer.class),      // getInt would turn NULL (not assessed) into 0
                rs.getObject("mpg_highway", Integer.class),
                rs.getBigDecimal("reliability_score"),   // NUMERIC, exact; NULL stays null (not assessed)
                Drivetrain.valueOf(rs.getString("drivetrain")),
                rs.getInt("engine_cylinders"),
                Transmission.valueOf(rs.getString("transmission")),
                rs.getBigDecimal("aftermarket_support"),
                rs.getBoolean("discontinued"),
                rs.getInt("cargo_capacity_lbs"),
                rs.getInt("seating_capacity"),
                powertrain == null ? null : Powertrain.valueOf(powertrain),
                wholeNumber(rs.getBigDecimal("mpg_combined_official"), publicId),
                provenance(rs),
                forShoppers(rs, "reliability", publicId, ShopperAssessment::reliability),
                forShoppers(rs, "aftermarket", publicId, ShopperAssessment::aftermarket));
    }

    /**
     * The band description and notes of the published assessment in {@code <prefix>_assessment_id}; null when the
     * score does not come from one (not assessed, or fixture data).
     *
     * @throws RepositoryException if the published assessment has no band: the database refuses to submit one
     *                             without a band (V6), so its guards were bypassed; never shown without its words
     */
    private static ShopperAssessment forShoppers(ResultSet rs, String prefix, String publicId,
                                                 BiFunction<Integer, List<String>, ShopperAssessment> make)
            throws SQLException {
        Integer assessmentId = rs.getObject(prefix + "_assessment_id", Integer.class);
        if (assessmentId == null) {
            return null;
        }
        Integer band = rs.getObject(prefix + "_band", Integer.class);
        if (band == null) {
            throw new RepositoryException("Refusing to read car " + publicId + ": its published " + prefix
                    + " assessment " + assessmentId + " has no band", null);
        }
        Array notes = rs.getArray(prefix + "_notes");
        try {
            return make.apply(band, List.of((String[]) notes.getArray()));
        } finally {
            notes.free();
        }
    }

    /** Exact: a label figure with a fraction is refused, never rounded (the database also refuses to store one). */
    private static Integer wholeNumber(BigDecimal value, String publicId) {
        if (value == null) {
            return null;
        }
        try {
            return value.intValueExact();
        } catch (ArithmeticException e) {
            throw new RepositoryException("Car " + publicId + ": official combined MPG " + value
                    + " is not a whole number; refusing to round it", e);
        }
    }

    private static FuelEconomyProvenance provenance(ResultSet rs) throws SQLException {
        String sourceKind = rs.getString("fe_source_kind");
        if (sourceKind == null) {
            return null;
        }
        Date stated = rs.getDate("fe_source_stated_date");
        return new FuelEconomyProvenance(
                sourceKind,
                rs.getString("fe_value_kind"),
                rs.getString("fe_year_status"),
                stated == null ? null : stated.toLocalDate(),
                rs.getObject("fe_retrieved_at", OffsetDateTime.class),
                rs.getObject("fe_snapshot_at", OffsetDateTime.class));
    }
}
