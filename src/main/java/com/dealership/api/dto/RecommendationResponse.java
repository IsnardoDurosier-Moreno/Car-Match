package com.dealership.api.dto;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.CarRecommendation;
import com.dealership.model.Drivetrain;
import com.dealership.model.Exclusion;
import com.dealership.model.FuelEconomyProvenance;
import com.dealership.model.MpgSource;
import com.dealership.model.Powertrain;
import com.dealership.model.ShopperAssessment;
import com.dealership.model.Transmission;
import com.dealership.service.RecommendationResult;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

public class RecommendationResponse {

    private final List<RecommendationItem> recommendations;
    private final List<Exclusion> exclusions;

    public RecommendationResponse(List<RecommendationItem> recommendations, List<Exclusion> exclusions) {
        this.recommendations = recommendations;
        this.exclusions = exclusions;
    }

    public List<RecommendationItem> getRecommendations() {
        return recommendations;
    }

    /** Cars left out for a stated reason (e.g. FUEL_ECONOMY_NOT_VERIFIED); empty when none. */
    public List<Exclusion> getExclusions() {
        return exclusions;
    }

    public static RecommendationResponse from(List<CarRecommendation> recommendations) {
        return new RecommendationResponse(recommendations.stream().map(RecommendationItem::from).toList(), List.of());
    }

    public static RecommendationResponse from(RecommendationResult result) {
        return new RecommendationResponse(result.recommendations().stream().map(RecommendationItem::from).toList(),
                result.exclusions());
    }

    public static class RecommendationItem {
        private final int rank;
        private final double matchPercentage;
        private final CarDto car;

        public RecommendationItem(int rank, double matchPercentage, CarDto car) {
            this.rank = rank;
            this.matchPercentage = matchPercentage;
            this.car = car;
        }

        public int getRank() {
            return rank;
        }

        public double getMatchPercentage() {
            return matchPercentage;
        }

        public CarDto getCar() {
            return car;
        }

        static RecommendationItem from(CarRecommendation rec) {
            return new RecommendationItem(rec.getRank(), rec.getMatchPercentage(), CarDto.from(rec.getCar()));
        }
    }

    /**
     * A car in the API. Fuel economy, kept apart on purpose:
     * <ul>
     *   <li>{@code mpgAverage}: the plain city/highway average that scoring and the minimum-MPG filter use</li>
     *   <li>{@code mpgCombined}: EPA's official combined MPG from the selected source record (not the average)</li>
     *   <li>{@code mpgSource}: SOURCE_RECORD or FIXTURE (made-up demo data)</li>
     *   <li>{@code powertrain}: the source record's class; null = not verified</li>
     *   <li>{@code fuelEconomySource}: where the figures come from, including a PRELIMINARY model year</li>
     * </ul>
     * Each is null in JSON when absent: missing MPG is never 0.
     * <p>
     * Reliability and aftermarket support are words only (Stage 6 item 6, owner 2026-12-30): {@code reliability} and
     * {@code aftermarket} carry the band description and the shopper notes of the published assessment, null when
     * there is none. The scores rank the cars but are never sent; there is deliberately no field for them.
     */
    public static class CarDto {
        private final String id;
        private final String make;
        private final String model;
        private final int year;
        private final BodyStyle bodyStyle;
        private final BigDecimal msrp;
        private final BigDecimal usedMarketValue;
        private final int horsepower;
        private final Integer mpgAverage;
        private final Integer mpgCombined;
        private final MpgSource mpgSource;
        private final Powertrain powertrain;
        private final FuelEconomySourceDto fuelEconomySource;
        private final Drivetrain drivetrain;
        private final int engineCylinders;
        private final Transmission transmission;
        private final ShopperAssessmentDto reliability;   // null in JSON: no published assessment
        private final ShopperAssessmentDto aftermarket;   // as reliability

        public CarDto(
                String id, String make, String model, int year, BodyStyle bodyStyle,
                BigDecimal msrp, BigDecimal usedMarketValue, int horsepower, Integer mpgAverage, Integer mpgCombined,
                MpgSource mpgSource, Powertrain powertrain, FuelEconomySourceDto fuelEconomySource,
                Drivetrain drivetrain, int engineCylinders, Transmission transmission,
                ShopperAssessmentDto reliability, ShopperAssessmentDto aftermarket) {
            this.id = id;
            this.make = make;
            this.model = model;
            this.year = year;
            this.bodyStyle = bodyStyle;
            this.msrp = msrp;
            this.usedMarketValue = usedMarketValue;
            this.horsepower = horsepower;
            this.mpgAverage = mpgAverage;
            this.mpgCombined = mpgCombined;
            this.mpgSource = mpgSource;
            this.powertrain = powertrain;
            this.fuelEconomySource = fuelEconomySource;
            this.drivetrain = drivetrain;
            this.engineCylinders = engineCylinders;
            this.transmission = transmission;
            this.reliability = reliability;
            this.aftermarket = aftermarket;
        }

        public String getId() { return id; }
        public String getMake() { return make; }
        public String getModel() { return model; }
        public int getYear() { return year; }
        public BodyStyle getBodyStyle() { return bodyStyle; }
        public BigDecimal getMsrp() { return msrp; }
        public BigDecimal getUsedMarketValue() { return usedMarketValue; }
        public int getHorsepower() { return horsepower; }
        public Integer getMpgAverage() { return mpgAverage; }
        public Integer getMpgCombined() { return mpgCombined; }
        public MpgSource getMpgSource() { return mpgSource; }
        public Powertrain getPowertrain() { return powertrain; }
        public FuelEconomySourceDto getFuelEconomySource() { return fuelEconomySource; }
        public Drivetrain getDrivetrain() { return drivetrain; }
        public int getEngineCylinders() { return engineCylinders; }
        public Transmission getTransmission() { return transmission; }
        public ShopperAssessmentDto getReliability() { return reliability; }
        public ShopperAssessmentDto getAftermarket() { return aftermarket; }

        public static CarDto from(Car car) {
            return new CarDto(
                    car.getId(), car.getMake(), car.getModel(), car.getYear(), car.getBodyStyle(),
                    car.getMsrp(), car.getUsedMarketValue(), car.getHorsepower(), car.getMpgAverage(),
                    car.getMpgCombinedOfficial(), car.getMpgSource(), car.getPowertrain(),
                    FuelEconomySourceDto.from(car.getFuelEconomyProvenance()),
                    car.getDrivetrain(), car.getEngineCylinders(), car.getTransmission(),
                    ShopperAssessmentDto.from(car.getReliabilityForShoppers()),
                    ShopperAssessmentDto.from(car.getAftermarketForShoppers()));
        }
    }

    /** A published assessment for shoppers: the band description and the notes (an empty list when none). */
    public record ShopperAssessmentDto(String description, List<String> notes) {

        static ShopperAssessmentDto from(ShopperAssessment a) {
            return a == null ? null : new ShopperAssessmentDto(a.description(), a.notes());
        }
    }

    /** Where the fuel-economy figures come from; null in JSON when there is no source record. */
    public record FuelEconomySourceDto(String sourceKind, String valueKind, String yearStatus,
                                       LocalDate sourceStatedDate, OffsetDateTime retrievedAt,
                                       OffsetDateTime snapshotAt) {

        static FuelEconomySourceDto from(FuelEconomyProvenance p) {
            return p == null ? null : new FuelEconomySourceDto(p.sourceKind(), p.valueKind(), p.yearStatus(),
                    p.sourceStatedDate(), p.retrievedAt(), p.snapshotAt());
        }
    }
}
