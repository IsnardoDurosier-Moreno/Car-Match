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
    // Gasoline MPG (window-sticker city and highway), both or neither. null = not assessed: no verified gasoline MPG
    // (always the case for a BEV or PHEV, option A). Never 0, never estimated, never MPGe.
    private final Integer mpgCity;
    private final Integer mpgHighway;
    // 1-100 with decimals as published (rubric version 1 calculates it, never rounded), or null: not assessed yet
    // (see CURATION.md).
    private final BigDecimal reliabilityScore;
    private final Drivetrain drivetrain;
    private final int engineCylinders;
    private final Transmission transmission;
    private final BigDecimal aftermarketSupport; // as reliabilityScore
    private final boolean discontinuedMake;
    private final int cargoCapacityLbs;
    private final int seatingCapacity;
    // From the selected fuel-economy record (V5); all null when there is none, e.g. fixture data.
    private final Powertrain powertrain;
    private final Integer mpgCombinedOfficial;          // EPA's own combined figure, GASOLINE/CONVENTIONAL_HYBRID only
    private final FuelEconomyProvenance fuelEconomyProvenance;
    // From the published assessments: the band description and notes shoppers see instead of the scores; null when
    // there is no published assessment (the score, if any, is then fixture data).
    private final ShopperAssessment reliabilityForShoppers;
    private final ShopperAssessment aftermarketForShoppers;

    /** A car without a fuel-economy source record: its MPG, if any, is fixture data. */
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
            Integer mpgCity,
            Integer mpgHighway,
            BigDecimal reliabilityScore,
            Drivetrain drivetrain,
            int engineCylinders,
            Transmission transmission,
            BigDecimal aftermarketSupport,
            boolean discontinuedMake,
            int cargoCapacityLbs,
            int seatingCapacity) {
        this(id, make, model, trim, year, bodyStyle, msrp, usedMarketValue, horsepower, mpgCity, mpgHighway,
                reliabilityScore, drivetrain, engineCylinders, transmission, aftermarketSupport, discontinuedMake,
                cargoCapacityLbs, seatingCapacity, null, null, null);
    }

    /**
     * A car with its fuel-economy source: the selected record's powertrain, EPA's official combined MPG and the
     * record's provenance (each null when absent).
     *
     * @throws IllegalArgumentException if only one of city and highway MPG is given, or official combined MPG is
     *                                  given without provenance
     */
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
            Integer mpgCity,
            Integer mpgHighway,
            BigDecimal reliabilityScore,
            Drivetrain drivetrain,
            int engineCylinders,
            Transmission transmission,
            BigDecimal aftermarketSupport,
            boolean discontinuedMake,
            int cargoCapacityLbs,
            int seatingCapacity,
            Powertrain powertrain,
            Integer mpgCombinedOfficial,
            FuelEconomyProvenance fuelEconomyProvenance) {
        this(id, make, model, trim, year, bodyStyle, msrp, usedMarketValue, horsepower, mpgCity, mpgHighway,
                reliabilityScore, drivetrain, engineCylinders, transmission, aftermarketSupport, discontinuedMake,
                cargoCapacityLbs, seatingCapacity, powertrain, mpgCombinedOfficial, fuelEconomyProvenance, null, null);
    }

    /**
     * A car with what shoppers are told about its published assessments (Stage 6 item 6): each null when the score
     * does not come from a published assessment (not assessed, or fixture data, whose bands no reviewer chose).
     *
     * @throws IllegalArgumentException as the constructor above, or if a shopper assessment is given without its
     *                                  score (a published assessment always publishes one)
     */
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
            Integer mpgCity,
            Integer mpgHighway,
            BigDecimal reliabilityScore,
            Drivetrain drivetrain,
            int engineCylinders,
            Transmission transmission,
            BigDecimal aftermarketSupport,
            boolean discontinuedMake,
            int cargoCapacityLbs,
            int seatingCapacity,
            Powertrain powertrain,
            Integer mpgCombinedOfficial,
            FuelEconomyProvenance fuelEconomyProvenance,
            ShopperAssessment reliabilityForShoppers,
            ShopperAssessment aftermarketForShoppers) {
        if (reliabilityForShoppers != null && reliabilityScore == null) {
            throw new IllegalArgumentException(id + ": a reliability assessment for shoppers needs its published "
                    + "score");
        }
        if (aftermarketForShoppers != null && aftermarketSupport == null) {
            throw new IllegalArgumentException(id + ": an aftermarket assessment for shoppers needs its published "
                    + "score");
        }
        if ((mpgCity == null) != (mpgHighway == null)) {
            throw new IllegalArgumentException(id + ": city and highway MPG go together (both or neither)");
        }
        if (mpgCombinedOfficial != null && fuelEconomyProvenance == null) {
            throw new IllegalArgumentException(id + ": official combined MPG needs its source record");
        }
        // EPA's official combined MPG is a gasoline figure: a BEV has none, and a PHEV's gasoline-mode combined MPG
        // is not its official combined MPG (option A). An unverified powertrain can't carry one either.
        if (mpgCombinedOfficial != null && (powertrain == null || !powertrain.usesGasolineMpg())) {
            throw new IllegalArgumentException(id + ": official combined MPG applies only to a GASOLINE or "
                    + "CONVENTIONAL_HYBRID record, not to " + (powertrain == null ? "an unverified powertrain"
                    : powertrain));
        }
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
        this.powertrain = powertrain;
        this.mpgCombinedOfficial = mpgCombinedOfficial;
        this.fuelEconomyProvenance = fuelEconomyProvenance;
        this.reliabilityForShoppers = reliabilityForShoppers;
        this.aftermarketForShoppers = aftermarketForShoppers;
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

    /** Gasoline city MPG, or null if not assessed. */
    public Integer getMpgCity() {
        return mpgCity;
    }

    /** Gasoline highway MPG, or null if not assessed. */
    public Integer getMpgHighway() {
        return mpgHighway;
    }

    /**
     * The plain average of city and highway MPG, {@code (city + highway) / 2} in whole numbers: what the scorer and
     * the minimum-MPG filter use. It is <b>not</b> EPA's combined figure (a 55/45 harmonic weighting, see
     * {@link #getMpgCombinedOfficial()}). Null when MPG is not assessed: no arithmetic is done on missing MPG.
     */
    public Integer getMpgAverage() {
        if (mpgCity == null || mpgHighway == null) {
            return null;
        }
        return (mpgCity + mpgHighway) / 2;
    }

    /** EPA's official combined MPG from the selected source record; null when there is none. Not used for scoring. */
    public Integer getMpgCombinedOfficial() {
        return mpgCombinedOfficial;
    }

    /** The selected source record's powertrain class; null when unverified (no record, or unclassified). */
    public Powertrain getPowertrain() {
        return powertrain;
    }

    /** Where the published fuel economy comes from; null when there is no source record. */
    public FuelEconomyProvenance getFuelEconomyProvenance() {
        return fuelEconomyProvenance;
    }

    /** Where the MPG comes from, or null when there is no MPG. */
    public MpgSource getMpgSource() {
        if (mpgCity == null) {
            return null;
        }
        return fuelEconomyProvenance != null ? MpgSource.SOURCE_RECORD : MpgSource.FIXTURE;
    }

    /**
     * The published reliability score (1-100, decimals kept), or null if this configuration has not been assessed
     * yet.
     */
    public BigDecimal getReliabilityScore() {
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

    /** The published aftermarket-support score (1-100, decimals kept), or null if not assessed yet. */
    public BigDecimal getAftermarketSupport() {
        return aftermarketSupport;
    }

    /** What shoppers see about reliability instead of the score; null without a published assessment. */
    public ShopperAssessment getReliabilityForShoppers() {
        return reliabilityForShoppers;
    }

    /** What shoppers see about aftermarket support instead of the score; null without a published assessment. */
    public ShopperAssessment getAftermarketForShoppers() {
        return aftermarketForShoppers;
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
