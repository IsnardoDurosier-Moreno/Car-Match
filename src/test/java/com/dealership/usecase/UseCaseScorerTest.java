package com.dealership.usecase;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.preference.VehicleUseCase;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Exact values for every use case (issue #16). Each expected value is written as the arithmetic in
 * UseCaseScorer, so a reader can check it by hand: a scale maps a value linearly onto 0-100 between two
 * bounds and clamps it; "match" scores apply when the car has the listed body style, drivetrain or
 * transmission, otherwise the fallback (body 40, drivetrain 45, transmission 50).
 */
class UseCaseScorerTest {

    private static final double DELTA = 1e-9;

    private final UseCaseScorer scorer = new UseCaseScorer();

    /**
     * A sedan in the middle of most ranges: 300 hp, 30/40 mpg (35 combined), RWD, manual, aftermarket 70,
     * used value $20,000, cargo 5,000 lbs, 5 seats, make still produced.
     */
    private static final Car SEDAN = new Car("t1", "Make", "Model", "Base", 2024, BodyStyle.SEDAN,
            BigDecimal.valueOf(30000), BigDecimal.valueOf(20000),
            300, 30, 40, BigDecimal.valueOf(80), Drivetrain.RWD, 6, Transmission.MANUAL,
            BigDecimal.valueOf(70), false, 5000, 5);

    /**
     * Values past the bounds, to check clamping and the "match" branches: a coupe from a discontinued make,
     * 700 hp, 15/15 mpg, AWD, DCT, aftermarket 90.
     */
    private static final Car COUPE = new Car("t2", "Make", "Model", "Base", 2024, BodyStyle.COUPE,
            BigDecimal.valueOf(90000), BigDecimal.valueOf(60000),
            700, 15, 15, BigDecimal.valueOf(70), Drivetrain.AWD, 8, Transmission.DCT,
            BigDecimal.valueOf(90), true, 500, 2);

    /** A truck past the towing bounds: 4WD, 15,000 lbs cargo, 3 seats. */
    private static final Car TRUCK = new Car("t3", "Make", "Model", "Base", 2024, BodyStyle.TRUCK,
            BigDecimal.valueOf(50000), BigDecimal.valueOf(2000),
            400, 18, 24, BigDecimal.valueOf(80), Drivetrain.FOUR_WD, 8, Transmission.AUTOMATIC,
            BigDecimal.valueOf(75), false, 15000, 3);

    private double score(Car car, VehicleUseCase useCase) {
        return scorer.score(car, useCase);
    }

    @Test
    void dailyDriving() {
        // mpg scaled 20-50: (35 - 20) * 100 / 30 = 50; sedan is a daily body style: 70
        assertEquals((50 + 70) / 2.0, score(SEDAN, VehicleUseCase.DAILY_DRIVING), DELTA);
        // 15 mpg is below the scale: clamped to 0; coupe is not a daily body style: 40
        assertEquals((0 + 40) / 2.0, score(COUPE, VehicleUseCase.DAILY_DRIVING), DELTA);
    }

    @Test
    void project() {
        // aftermarket 70; RWD 85; sedan not a project body style: 40
        assertEquals((70 + 85 + 40) / 3.0, score(SEDAN, VehicleUseCase.PROJECT), DELTA);
        // aftermarket 90; AWD 50; coupe: 75
        assertEquals((90 + 50 + 75) / 3.0, score(COUPE, VehicleUseCase.PROJECT), DELTA);
    }

    @Test
    void race() {
        // hp scaled 200-600: (300 - 200) * 100 / 400 = 25; sedan 40; manual 90
        assertEquals((25 + 40 + 90) / 3.0, score(SEDAN, VehicleUseCase.RACE), DELTA);
        // 700 hp clamped to 100; coupe 80; DCT 90
        assertEquals((100 + 80 + 90) / 3.0, score(COUPE, VehicleUseCase.RACE), DELTA);
    }

    @Test
    void track() {
        // hp scaled 250-550: (300 - 250) * 100 / 300; RWD 90; manual 85
        assertEquals((50 * 100.0 / 300 + 90 + 85) / 3.0, score(SEDAN, VehicleUseCase.TRACK), DELTA);
        // 700 hp clamped to 100; AWD 70; DCT 85
        assertEquals((100 + 70 + 85) / 3.0, score(COUPE, VehicleUseCase.TRACK), DELTA);
    }

    @Test
    void showCar() {
        // aftermarket 70; sedan 40; make still produced 55
        assertEquals((70 + 40 + 55) / 3.0, score(SEDAN, VehicleUseCase.SHOW_CAR), DELTA);
        // aftermarket 90; coupe 85; discontinued make 75
        assertEquals((90 + 85 + 75) / 3.0, score(COUPE, VehicleUseCase.SHOW_CAR), DELTA);
    }

    @Test
    void towing() {
        // cargo scaled 3,000-12,000: (5000 - 3000) * 100 / 9000; sedan 40; RWD is not AWD/4WD: 45
        assertEquals((2000 * 100.0 / 9000 + 40 + 45) / 3.0, score(SEDAN, VehicleUseCase.TOWING), DELTA);
        // 15,000 lbs clamped to 100; truck 90; 4WD 85
        assertEquals((100 + 90 + 85) / 3.0, score(TRUCK, VehicleUseCase.TOWING), DELTA);
    }

    @Test
    void storage() {
        // cheaper used value scores higher: 100 - (20000 - 3000) * 100 / 27000, averaged with a constant 60
        assertEquals((100 - 17000 * 100.0 / 27000 + 60) / 2.0, score(SEDAN, VehicleUseCase.STORAGE), DELTA);
        // $2,000 is below the scale: 100 - 0 = 100
        assertEquals((100 + 60) / 2.0, score(TRUCK, VehicleUseCase.STORAGE), DELTA);
        // $60,000 is above it: 100 - 100 = 0
        assertEquals((0 + 60) / 2.0, score(COUPE, VehicleUseCase.STORAGE), DELTA);
    }

    @Test
    void hauling() {
        // cargo scaled 2,000-8,000: (5000 - 2000) * 100 / 6000 = 50; seats scaled 5-15: 0; sedan 40
        assertEquals((50 + 0 + 40) / 3.0, score(SEDAN, VehicleUseCase.HAULING), DELTA);
        // cargo clamped to 100; 3 seats clamped to 0; truck 85
        assertEquals((100 + 0 + 85) / 3.0, score(TRUCK, VehicleUseCase.HAULING), DELTA);
    }

    @Test
    void everyUseCaseScoresWithinZeroToHundred() {
        for (Car car : new Car[] {SEDAN, COUPE, TRUCK}) {
            for (VehicleUseCase useCase : VehicleUseCase.values()) {
                double s = score(car, useCase);
                assertTrue(s >= 0 && s <= 100, car.getId() + " " + useCase + " = " + s);
            }
        }
    }

    @Test
    void primaryOnlyIsTheUseCaseScore() {
        assertEquals(score(SEDAN, VehicleUseCase.DAILY_DRIVING),
                scorer.scoreForAllUseCases(SEDAN, VehicleUseCase.DAILY_DRIVING, null), DELTA);
        assertEquals(score(SEDAN, VehicleUseCase.DAILY_DRIVING),
                scorer.scoreForAllUseCases(SEDAN, VehicleUseCase.DAILY_DRIVING, Set.of()), DELTA);
    }

    @Test
    void secondaryUseCasesCountHalf() {
        double daily = score(SEDAN, VehicleUseCase.DAILY_DRIVING);
        double project = score(SEDAN, VehicleUseCase.PROJECT);
        double hauling = score(SEDAN, VehicleUseCase.HAULING);

        // weights 1 + 0.5 + 0.5 = 2
        assertEquals((daily + 0.5 * project + 0.5 * hauling) / 2.0,
                scorer.scoreForAllUseCases(SEDAN, VehicleUseCase.DAILY_DRIVING,
                        EnumSet.of(VehicleUseCase.PROJECT, VehicleUseCase.HAULING)), DELTA);
    }
}
