package com.dealership.model;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * A <b>catalogue entry</b>: one trim of one model year (e.g. 2024 Honda Civic Sport), with its specs,
 * typical new price (MSRP), and typical used value. It describes a kind of car, not one physical
 * vehicle: there is no VIN, mileage, color, or individual asking price. Identified by
 * make + model + year + trim, matching the database's unique keys. See ARCHITECTURE.md, design note 11.
 */
public class Car {

    private final String id;
    private final String make;
    private final String model;
    private final String trim;
    private final int year;
    private final BodyStyle bodyStyle;
    private final BigDecimal msrp;
    private final BigDecimal usedMarketValue;
    private final int horsepower;
    private final int mpgCity;
    private final int mpgHighway;
    private final Integer reliabilityScore;   // 1-100, or null: not assessed yet (see CURATION.md)
    private final Drivetrain drivetrain;
    private final int engineCylinders;
    private final Transmission transmission;
    private final Integer aftermarketSupport; // 1-100, or null: not assessed yet
    private final boolean discontinuedMake;
    private final int cargoCapacityLbs;
    private final int seatingCapacity;

    public Car(
            String id,
            String make,
            String model,
            String trim,
            int year,
            BodyStyle bodyStyle,
            BigDecimal msrp,
            BigDecimal usedMarketValue,
            int horsepower,
            int mpgCity,
            int mpgHighway,
            Integer reliabilityScore,
            Drivetrain drivetrain,
            int engineCylinders,
            Transmission transmission,
            Integer aftermarketSupport,
            boolean discontinuedMake,
            int cargoCapacityLbs,
            int seatingCapacity) {
        this.id = id;
        this.make = make;
        this.model = model;
        this.trim = trim;
        this.year = year;
        this.bodyStyle = bodyStyle;
        this.msrp = msrp;
        this.usedMarketValue = usedMarketValue;
        this.horsepower = horsepower;
        this.mpgCity = mpgCity;
        this.mpgHighway = mpgHighway;
        this.reliabilityScore = reliabilityScore;
        this.drivetrain = drivetrain;
        this.engineCylinders = engineCylinders;
        this.transmission = transmission;
        this.aftermarketSupport = aftermarketSupport;
        this.discontinuedMake = discontinuedMake;
        this.cargoCapacityLbs = cargoCapacityLbs;
        this.seatingCapacity = seatingCapacity;
    }

    public String getId() {
        return id;
    }

    public String getMake() {
        return make;
    }

    public String getModel() {
        return model;
    }

    /** Trim level, e.g. "Sport" or "LE"; "Base" when the source has no specific trim. */
    public String getTrim() {
        return trim;
    }

    public int getYear() {
        return year;
    }

    public BodyStyle getBodyStyle() {
        return bodyStyle;
    }

    public BigDecimal getMsrp() {
        return msrp;
    }

    public BigDecimal getUsedMarketValue() {
        return usedMarketValue;
    }

    public int getHorsepower() {
        return horsepower;
    }

    public int getMpgCity() {
        return mpgCity;
    }

    public int getMpgHighway() {
        return mpgHighway;
    }

    public int getMpgCombined() {
        return (mpgCity + mpgHighway) / 2;
    }

    /** The approved reliability score (1-100), or null if this configuration has not been assessed yet. */
    public Integer getReliabilityScore() {
        return reliabilityScore;
    }

    public Drivetrain getDrivetrain() {
        return drivetrain;
    }

    public int getEngineCylinders() {
        return engineCylinders;
    }

    public Transmission getTransmission() {
        return transmission;
    }

    /** The approved aftermarket-support score (1-100), or null if not assessed yet. */
    public Integer getAftermarketSupport() {
        return aftermarketSupport;
    }

    public boolean isDiscontinuedMake() {
        return discontinuedMake;
    }

    public int getCargoCapacityLbs() {
        return cargoCapacityLbs;
    }

    public int getSeatingCapacity() {
        return seatingCapacity;
    }

    /**
     * Whether this model year is still sold new: its model year is this year or later.
     * Under the catalogue view this is the real meaning of "new", not a guess about one vehicle.
     */
    public boolean isNewModelYear(int currentYear) {
        return currentYear - year < 1;
    }

    /**
     * The single price rule: the typical price of this catalogue entry today. MSRP while the
     * model year is sold new, otherwise the typical used value. Never what the user asked for.
     */
    public BigDecimal getEffectivePrice(int currentYear) {
        return isNewModelYear(currentYear) ? msrp : usedMarketValue;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        Car car = (Car) o;
        return Objects.equals(id, car.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return year + " " + make + " " + model + " " + trim;
    }
}
