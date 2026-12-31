package com.dealership.filter;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CarFilterTest {

    private CarFilter filter;
    private Car testCar;

    @BeforeEach
    void setUp() {
        filter = new CarFilter(2026); // fixed "today" so results don't drift with the real date
        testCar = new Car(
                "test-1", "Honda", "Civic", "Base", 2024, BodyStyle.SEDAN,
                BigDecimal.valueOf(24500), BigDecimal.valueOf(22000),
                158, 32, 42, BigDecimal.valueOf(88), Drivetrain.FWD, 4, Transmission.CVT,
                BigDecimal.valueOf(72), false, 500, 5);
    }

    @Test
    void passesWhenAllCriteriaMet() {
        CarFilter filterIn2024 = new CarFilter(2024); // in 2024, a 2024 Civic is new
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .condition(VehicleCondition.NEW)
                .minPassengers(4)
                .build();

        assertTrue(filterIn2024.passes(testCar, prefs));
    }

    @Test
    void rejectsWhenOverBudget() {
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(10000))
                .budgetMax(BigDecimal.valueOf(15000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .condition(VehicleCondition.NEW)
                .build();

        assertFalse(filter.passes(testCar, prefs));
    }

    @Test
    void usesUsedPriceForUsedCondition() {
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(25000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .condition(VehicleCondition.USED)
                .build();

        assertTrue(filter.passes(testCar, prefs));
    }

    @Test
    void rejectsWrongBodyStyle() {
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .vehicleTypes(Set.of(BodyStyle.TRUCK))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertFalse(filter.passes(testCar, prefs));
    }

    @Test
    void rejectsInsufficientPassengers() {
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .minPassengers(7)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertFalse(filter.passes(testCar, prefs));
    }

    @Test
    void rejectsCarBelowRequiredBudgetMin() {
        // Used price 22,000 is below a *required* minimum of 23,000
        UserPreferences prefs = UserPreferences.builder()
                .requiredBudgetMin(BigDecimal.valueOf(23000))
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertFalse(filter.passes(testCar, prefs));
    }

    @Test
    void keepsCarBelowPreferredMinMpg() {
        // Civic combined MPG is 37; a *preferred* minimum of 40 must not remove it
        UserPreferences prefs = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .preferredMinMpg(40)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertTrue(filter.passes(testCar, prefs));
    }

    @Test
    void keepsCarOutsidePreferredHorsepowerRange() {
        // Civic has 158 hp; a *preferred* 200-300 hp range must not remove it
        UserPreferences prefs = UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .preferredMinHorsepower(200)
                .preferredMaxHorsepower(300)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertTrue(filter.passes(testCar, prefs));
    }

    @Test
    void rejectsLowMpg() {
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .requiredMinMpg(40)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertFalse(filter.passes(testCar, prefs));
    }

    @Test
    void rejectsHorsepowerOutsideRange() {
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .requiredMinHorsepower(200)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertFalse(filter.passes(testCar, prefs));
    }

    @Test
    void rejectsWrongRequiredDrivetrain() {
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .requiredDrivetrains(Set.of(Drivetrain.AWD))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertFalse(filter.passes(testCar, prefs));
    }

    @Test
    void keepsCarWhenPreferredDrivetrainDoesNotMatch() {
        // FWD car, user *prefers* AWD: a preference must not remove the car
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .preferredDrivetrains(Set.of(Drivetrain.AWD))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertTrue(filter.passes(testCar, prefs));
    }

    @Test
    void rejectsWrongRequiredTransmission() {
        // CVT car, user *requires* a manual
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .requiredTransmissions(Set.of(Transmission.MANUAL))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertFalse(filter.passes(testCar, prefs));
    }

    @Test
    void keepsCarPricedBelowBudgetMin() {
        // Used price 22,000 is below the 23,000 minimum: still affordable, so it stays
        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(23000))
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertTrue(filter.passes(testCar, prefs));
    }

    @Test
    void rejectsUsedCarWhenNewRequested() {
        Car oldCar = new Car(
                "old-1", "Toyota", "Camry", "Base", 1998, BodyStyle.SEDAN,
                BigDecimal.valueOf(20000), BigDecimal.valueOf(3500),
                133, 23, 31, BigDecimal.valueOf(82), Drivetrain.FWD, 4, Transmission.AUTOMATIC,
                BigDecimal.valueOf(50), false, 400, 5);

        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(1000))
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .condition(VehicleCondition.NEW)
                .build();

        assertFalse(filter.passes(oldCar, prefs));
    }

    // Boundary tests for the new/used rule (filter is fixed at 2026).
    // The budget covers both MSRP (24,500) and used value (22,000),
    // so the condition check is the only thing that can decide the result.

    @Test
    void treatsOneYearOldCarAsUsed() {
        Car car2025 = new Car(
                "t-2025", "Honda", "Civic", "Base", 2025, BodyStyle.SEDAN,
                BigDecimal.valueOf(24500), BigDecimal.valueOf(22000),
                158, 32, 42, BigDecimal.valueOf(88), Drivetrain.FWD, 4, Transmission.CVT,
                BigDecimal.valueOf(72), false, 500, 5);

        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .condition(VehicleCondition.USED)
                .build();

        // 2026 - 2025 = 1, and 1 < 1 is false, so the car is not new -> used
        assertTrue(filter.passes(car2025, prefs));
    }

    @Test
    void rejectsCurrentModelYearWhenUsedRequested() {
        Car car2026 = new Car(
                "t-2026", "Honda", "Civic", "Base", 2026, BodyStyle.SEDAN,
                BigDecimal.valueOf(24500), BigDecimal.valueOf(22000),
                158, 32, 42, BigDecimal.valueOf(88), Drivetrain.FWD, 4, Transmission.CVT,
                BigDecimal.valueOf(72), false, 500, 5);

        UserPreferences prefs = UserPreferences.builder()
                .preferredBudgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .condition(VehicleCondition.USED)
                .build();

        // 2026 - 2026 = 0, and 0 < 1 is true, so the car is new -> rejected for USED
        assertFalse(filter.passes(car2026, prefs));
    }
}
