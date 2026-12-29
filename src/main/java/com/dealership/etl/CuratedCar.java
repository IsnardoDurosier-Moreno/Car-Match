package com.dealership.etl;

import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One hand-curated catalogue entry (option A, DATA_SOURCES.md), as read from the curated file: one configuration
 * (one powertrain of one trim). Several rows may share a trim when it comes with different powertrains.
 * <p>
 * The engine is identified by {@code engineBuilder} and {@code engineCode} together (both or neither; null = not
 * known, never guessed). {@code transmissionCode} is the maker's code for the transmission, null if not known.
 * <p>
 * Reliability and aftermarket support are deliberately absent: they come only from approved assessments
 * (CURATION.md). MPG, drivetrain, transmission, and cylinders are curated from manufacturer specifications for now;
 * fueleconomy.gov may supply or cross-check them once its data is verified.
 */
public record CuratedCar(
        String id,
        String make,
        Integer makeDiscontinuedYear,
        String model,
        int year,
        String trim,
        BodyStyle bodyStyle,
        BigDecimal msrp,
        BigDecimal usedMarketValue,
        int horsepower,
        Integer mpgCity,                // null = not assessed (both or neither)
        Integer mpgHighway,
        Drivetrain drivetrain,
        String engineBuilder,
        String engineCode,
        int engineCylinders,
        Transmission transmission,
        String transmissionCode,
        int cargoCapacityLbs,
        Integer towingCapacityLbs,
        int seatingCapacity,
        String nhtsaRecallsModel,
        String nhtsaComplaintsModel,
        String sources,
        LocalDate asOf) {

    /** True when the engine is identified (builder and code both given). */
    public boolean hasKnownEngine() {
        return engineBuilder != null && engineCode != null;
    }
}
