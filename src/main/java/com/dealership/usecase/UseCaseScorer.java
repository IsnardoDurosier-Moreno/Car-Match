package com.dealership.usecase;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.preference.VehicleUseCase;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Set;

public class UseCaseScorer {

    /**
     * A use-case score that may be only partly known. Every component is known for most cars, so
     * {@code demonstrated == potential}. When a component is not assessed (aftermarket support in PROJECT and
     * SHOW_CAR; verified gasoline MPG in DAILY_DRIVING), that component demonstrates nothing and could be up to 100:
     * {@code demonstrated} counts only the known components, {@code potential} counts the missing one at 100. The
     * missing component is never given a value of its own.
     */
    public record Bounds(double demonstrated, double potential) {

        public boolean isComplete() {
            return demonstrated == potential;
        }
    }

    /**
     * The use-case score when every component is known.
     *
     * @throws IllegalStateException if a component is not assessed (use {@link #bounds} instead)
     */
    public double score(Car car, VehicleUseCase useCase) {
        return known(bounds(car, useCase), useCase);
    }

    /** The demonstrated and potential score for one use case. */
    public Bounds bounds(Car car, VehicleUseCase useCase) {
        return switch (useCase) {
            case DAILY_DRIVING -> scoreDailyDriving(car);
            case PROJECT -> scoreProject(car);
            case RACE -> exact(scoreRace(car));
            case TRACK -> exact(scoreTrack(car));
            case SHOW_CAR -> scoreShowCar(car);
            case TOWING -> exact(scoreTowing(car));
            case STORAGE -> exact(scoreStorage(car));
            case HAULING -> exact(scoreHauling(car));
        };
    }

    /**
     * The use-case score over the primary and secondary use cases when every component is known.
     *
     * @throws IllegalStateException if a component is not assessed (use {@link #boundsForAllUseCases} instead)
     */
    public double scoreForAllUseCases(Car car, VehicleUseCase primary, Set<VehicleUseCase> secondary) {
        return known(boundsForAllUseCases(car, primary, secondary), primary);
    }

    /** Primary counts 1, each secondary 0.5; the same weighting applies to the demonstrated and potential score. */
    public Bounds boundsForAllUseCases(Car car, VehicleUseCase primary, Set<VehicleUseCase> secondary) {
        double totalWeight = 1.0;
        Bounds first = bounds(car, primary);
        double demonstrated = first.demonstrated();
        double potential = first.potential();

        if (secondary != null && !secondary.isEmpty()) {
            double secondaryWeight = 0.5;
            totalWeight += secondary.size() * secondaryWeight;
            for (VehicleUseCase useCase : secondary) {
                Bounds next = bounds(car, useCase);
                demonstrated += next.demonstrated() * secondaryWeight;
                potential += next.potential() * secondaryWeight;
            }
        }

        return new Bounds(demonstrated / totalWeight, potential / totalWeight);
    }

    private static double known(Bounds bounds, VehicleUseCase useCase) {
        if (!bounds.isComplete()) {
            throw new IllegalStateException(useCase + " score is only partly assessed; use bounds()");
        }
        return bounds.demonstrated();
    }

    private static Bounds exact(double score) {
        return new Bounds(score, score);
    }

    // Reliability is not part of any use-case score: it is its own Criterion (RELIABILITY),
    // and it matters equally for every purpose. Counting it here too meant a user who rated
    // reliability 0 still had it scored through their use case.

    // MPG may not be assessed (null: no verified gasoline MPG, e.g. a BEV or PHEV). Then it demonstrates nothing and
    // could be up to 100, like aftermarket support below; no MPG is invented and no arithmetic is done on it.
    private Bounds scoreDailyDriving(Car car) {
        double bodyStyle = bodyStyleScore(car.getBodyStyle(),
                EnumSet.of(BodyStyle.SEDAN, BodyStyle.HATCHBACK, BodyStyle.CROSSOVER), 70);
        Integer mpgAverage = car.getMpgAverage();
        if (mpgAverage == null) {
            return averageWithUnassessed(null, bodyStyle);
        }
        double mpg = scaleMpg(mpgAverage, 20, 50);
        return exact(average(mpg, bodyStyle));
    }

    // Aftermarket support may not be assessed yet (null). Then it demonstrates nothing and could be up to 100;
    // see averageWithUnassessed. No value is invented for it.

    private Bounds scoreProject(Car car) {
        double rwdBonus = car.getDrivetrain() == Drivetrain.RWD ? 85 : 50;
        double bodyStyle = bodyStyleScore(car.getBodyStyle(),
                EnumSet.of(BodyStyle.COUPE, BodyStyle.CONVERTIBLE, BodyStyle.HATCHBACK), 75);
        return averageWithUnassessed(car.getAftermarketSupport(), rwdBonus, bodyStyle);
    }

    private double scoreRace(Car car) {
        double hp = scaleHorsepower(car.getHorsepower(), 200, 600);
        double lightweight = bodyStyleScore(car.getBodyStyle(),
                EnumSet.of(BodyStyle.COUPE, BodyStyle.CONVERTIBLE), 80);
        double transmission = transmissionScore(car.getTransmission(),
                EnumSet.of(Transmission.MANUAL, Transmission.DCT), 90);
        return average(hp, lightweight, transmission);
    }

    private double scoreTrack(Car car) {
        double hp = scaleHorsepower(car.getHorsepower(), 250, 550);
        double handling = car.getDrivetrain() == Drivetrain.RWD ? 90 : 70;
        double transmission = transmissionScore(car.getTransmission(),
                EnumSet.of(Transmission.MANUAL, Transmission.DCT), 85);
        return average(hp, handling, transmission);
    }

    private Bounds scoreShowCar(Car car) {
        double bodyStyle = bodyStyleScore(car.getBodyStyle(),
                EnumSet.of(BodyStyle.COUPE, BodyStyle.CONVERTIBLE), 85);
        double uniqueness = car.isDiscontinuedMake() ? 75 : 55;
        return averageWithUnassessed(car.getAftermarketSupport(), bodyStyle, uniqueness);
    }

    /**
     * Average of the known components plus one human-reviewed component that may be missing. Each component counts
     * equally either way. If it is missing, the demonstrated score counts only the known components (the missing one
     * adds no demonstrated points) and the potential score counts the missing one at 100.
     */
    private Bounds averageWithUnassessed(BigDecimal reviewed, double... known) {
        int parts = known.length + 1;
        double knownSum = 0;
        for (double value : known) {
            knownSum += value;
        }
        if (reviewed != null) {
            return exact((knownSum + reviewed.doubleValue()) / parts);
        }
        return new Bounds(knownSum / parts, (knownSum + 100) / parts);
    }

    private double scoreTowing(Car car) {
        double cargo = scaleValue(car.getCargoCapacityLbs(), 3000, 12000);
        double bodyStyle = bodyStyleScore(car.getBodyStyle(),
                EnumSet.of(BodyStyle.TRUCK, BodyStyle.SUV), 90);
        double drivetrain = drivetrainScore(car.getDrivetrain(),
                EnumSet.of(Drivetrain.FOUR_WD, Drivetrain.AWD), 85);
        return average(cargo, bodyStyle, drivetrain);
    }

    private double scoreStorage(Car car) {
        double value = 100 - scaleValue(car.getUsedMarketValue().doubleValue(), 3000, 30000);
        return average(value, 60);
    }

    private double scoreHauling(Car car) {
        double cargo = scaleValue(car.getCargoCapacityLbs(), 2000, 8000);
        double seats = scaleValue(car.getSeatingCapacity(), 5, 15);
        double bodyStyle = bodyStyleScore(car.getBodyStyle(),
                EnumSet.of(BodyStyle.VAN, BodyStyle.MINIVAN, BodyStyle.TRUCK, BodyStyle.SUV), 85);
        return average(cargo, seats, bodyStyle);
    }

    private double bodyStyleScore(BodyStyle actual, Set<BodyStyle> preferred, double matchScore) {
        return preferred.contains(actual) ? matchScore : 40;
    }

    private double drivetrainScore(Drivetrain actual, Set<Drivetrain> preferred, double matchScore) {
        return preferred.contains(actual) ? matchScore : 45;
    }

    private double transmissionScore(Transmission actual, Set<Transmission> preferred, double matchScore) {
        return preferred.contains(actual) ? matchScore : 50;
    }

    private double scaleMpg(int mpg, int min, int max) {
        return clamp((mpg - min) * 100.0 / (max - min));
    }

    private double scaleHorsepower(int hp, int min, int max) {
        return clamp((hp - min) * 100.0 / (max - min));
    }

    private double scaleValue(double value, double min, double max) {
        return clamp((value - min) * 100.0 / (max - min));
    }

    private double average(double... values) {
        double sum = 0;
        for (double value : values) {
            sum += value;
        }
        return sum / values.length;
    }

    private double clamp(double value) {
        return Math.max(0, Math.min(100, value));
    }
}
