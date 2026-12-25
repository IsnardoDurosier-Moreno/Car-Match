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
                "test-1", "Honda", "Civic", 2024, BodyStyle.SEDAN,
                BigDecimal.valueOf(24500), BigDecimal.valueOf(22000),
                158, 32, 42, 88, Drivetrain.FWD, 4, Transmission.CVT,
                72, false, 500, 5);
    }

    @Test
    void passesWhenAllCriteriaMet() {
        CarFilter filterIn2024 = new CarFilter(2024); // in 2024, a 2024 Civic is new
        UserPreferences prefs = UserPreferences.builder()
                .budgetMin(BigDecimal.valueOf(20000))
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
                .budgetMin(BigDecimal.valueOf(10000))
                .budgetMax(BigDecimal.valueOf(15000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .condition(VehicleCondition.NEW)
                .build();

        assertFalse(filter.passes(testCar, prefs));
    }

    @Test
    void usesUsedPriceForUsedCondition() {
        UserPreferences prefs = UserPreferences.builder()
                .budgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(25000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .condition(VehicleCondition.USED)
                .build();

        assertTrue(filter.passes(testCar, prefs));
    }

    @Test
    void rejectsWrongBodyStyle() {
        UserPreferences prefs = UserPreferences.builder()
                .budgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .vehicleTypes(Set.of(BodyStyle.TRUCK))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertFalse(filter.passes(testCar, prefs));
    }

    @Test
    void rejectsInsufficientPassengers() {
        UserPreferences prefs = UserPreferences.builder()
                .budgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .minPassengers(7)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertFalse(filter.passes(testCar, prefs));
    }

    @Test
    void rejectsLowMpg() {
        UserPreferences prefs = UserPreferences.builder()
                .budgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .minMpg(40)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertFalse(filter.passes(testCar, prefs));
    }

    @Test
    void rejectsHorsepowerOutsideRange() {
        UserPreferences prefs = UserPreferences.builder()
                .budgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .minHorsepower(200)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertFalse(filter.passes(testCar, prefs));
    }

    @Test
    void rejectsWrongDrivetrain() {
        UserPreferences prefs = UserPreferences.builder()
                .budgetMin(BigDecimal.valueOf(20000))
                .budgetMax(BigDecimal.valueOf(30000))
                .preferredDrivetrains(Set.of(Drivetrain.AWD))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .build();

        assertFalse(filter.passes(testCar, prefs));
    }

    @Test
    void rejectsUsedCarWhenNewRequested() {
        Car oldCar = new Car(
                "old-1", "Toyota", "Camry", 1998, BodyStyle.SEDAN,
                BigDecimal.valueOf(20000), BigDecimal.valueOf(3500),
                133, 23, 31, 82, Drivetrain.FWD, 4, Transmission.AUTOMATIC,
                50, false, 400, 5);

        UserPreferences prefs = UserPreferences.builder()
                .budgetMin(BigDecimal.valueOf(1000))
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .condition(VehicleCondition.NEW)
                .build();

        assertFalse(filter.passes(oldCar, prefs));
    }
}
