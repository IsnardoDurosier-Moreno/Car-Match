package com.dealership.etl;

import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One hand-curated catalogue entry (option A, DATA_SOURCES.md), as read from the curated file.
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
        int mpgCity,
        int mpgHighway,
        Drivetrain drivetrain,
        int engineCylinders,
        Transmission transmission,
        int cargoCapacityLbs,
        Integer towingCapacityLbs,
        int seatingCapacity,
        String nhtsaRecallsModel,
        String nhtsaComplaintsModel,
        String sources,
        LocalDate asOf) {
}
