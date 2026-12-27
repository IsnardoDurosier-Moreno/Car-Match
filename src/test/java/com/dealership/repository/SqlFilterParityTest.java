package com.dealership.repository;

import com.dealership.filter.CarFilter;
import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Filtering in SQL must accept exactly the cars CarFilter accepts. For each case, the ids from
 * JdbcCarRepository.findMatching (PostgreSQL) must equal the ids CarFilter keeps from the same 44 cars
 * in memory, in the same order. Cases sit on the boundaries where a SQL rule could drift from Java:
 * a price exactly at the budget, a half-MPG average, the new-vs-used year, and empty sets.
 */
class SqlFilterParityTest {

    private static final List<Car> CARS = new InMemoryCarRepository().findAll();

    private JdbcCarRepository database;

    @BeforeEach
    void setUp() throws Exception {
        String skipReason = TestDatabase.skipReason();
        assumeTrue(skipReason == null, () -> skipReason);
        database = new JdbcCarRepository(TestDatabase.dataSource());
    }

    private static UserPreferences prefs(UnaryOperator<UserPreferences.Builder> requirements) {
        return requirements.apply(UserPreferences.builder()
                        .budgetMax(BigDecimal.valueOf(1_000_000))
                        .primaryUseCase(VehicleUseCase.DAILY_DRIVING))
                .build();
    }

    private static Arguments of(String name, int year, UnaryOperator<UserPreferences.Builder> requirements) {
        return Arguments.of(name, year, prefs(requirements));
    }

    private static BigDecimal usd(long amount) {
        return BigDecimal.valueOf(amount);
    }

    static Stream<Arguments> cases() {
        return Stream.of(
                of("no requirements", 2026, b -> b),
                of("budget max 30k", 2026, b -> b.budgetMax(usd(30000))),
                of("budget max exactly a new car's MSRP (Civic 24,500 in 2024)", 2024, b -> b.budgetMax(usd(24500))),
                of("budget max one dollar under that MSRP", 2024, b -> b.budgetMax(usd(24499))),
                of("required min 30k, max 50k", 2026, b -> b.requiredBudgetMin(usd(30000)).budgetMax(usd(50000))),
                of("required min exactly a price (32,000)", 2024, b -> b.requiredBudgetMin(usd(32000))),
                of("budget in 2024: 2024 cars priced at MSRP", 2024, b -> b.budgetMax(usd(35000))),
                of("budget in 2025: same cars now priced used", 2025, b -> b.budgetMax(usd(35000))),
                of("one body type", 2026, b -> b.vehicleTypes(Set.of(BodyStyle.SEDAN))),
                of("several body types", 2026, b -> b.vehicleTypes(Set.of(BodyStyle.TRUCK, BodyStyle.SUV, BodyStyle.COUPE))),
                of("body type no car has", 2026, b -> b.vehicleTypes(Set.of(BodyStyle.CROSSOVER))),
                of("at least 7 seats", 2026, b -> b.minPassengers(7)),
                of("at least 5 seats (the most common count)", 2026, b -> b.minPassengers(5)),
                of("min MPG 30", 2026, b -> b.requiredMinMpg(30)),
                of("min MPG 36: Corolla averages (32+41)/2 = 36.5", 2026, b -> b.requiredMinMpg(36)),
                of("min MPG 37: just above the Corolla", 2026, b -> b.requiredMinMpg(37)),
                of("min horsepower 300", 2026, b -> b.requiredMinHorsepower(300)),
                of("max horsepower 200", 2026, b -> b.requiredMaxHorsepower(200)),
                of("horsepower 150-250", 2026, b -> b.requiredMinHorsepower(150).requiredMaxHorsepower(250)),
                of("required drivetrains AWD or 4WD", 2026, b -> b.requiredDrivetrains(Set.of(Drivetrain.AWD, Drivetrain.FOUR_WD))),
                of("required transmission manual", 2026, b -> b.requiredTransmissions(Set.of(Transmission.MANUAL))),
                of("new only, 2024", 2024, b -> b.condition(VehicleCondition.NEW)),
                of("used only, 2024", 2024, b -> b.condition(VehicleCondition.USED)),
                of("new only, 2026 (nothing is that new)", 2026, b -> b.condition(VehicleCondition.NEW)),
                of("everything at once", 2025, b -> b
                        .requiredBudgetMin(usd(15000)).budgetMax(usd(45000))
                        .vehicleTypes(Set.of(BodyStyle.SEDAN, BodyStyle.SUV, BodyStyle.HATCHBACK))
                        .minPassengers(5).requiredMinMpg(22)
                        .requiredMinHorsepower(140).requiredMaxHorsepower(350)
                        .requiredDrivetrains(Set.of(Drivetrain.FWD, Drivetrain.AWD))
                        .requiredTransmissions(Set.of(Transmission.AUTOMATIC, Transmission.CVT))
                        .condition(VehicleCondition.USED)),
                of("impossible budget", 2026, b -> b.budgetMax(usd(1000))));
    }

    private static List<String> expectedIds(UserPreferences prefs, int year) {
        CarFilter filter = new CarFilter(year);
        return CARS.stream().filter(car -> filter.passes(car, prefs)).map(Car::getId).toList();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void sqlFilterMatchesCarFilter(String name, int year, UserPreferences prefs) {
        List<String> actual = database.findMatching(prefs, year).stream().map(Car::getId).toList();

        assertEquals(expectedIds(prefs, year), actual);
    }

    /** Guards the cases themselves: if every case matched all cars or none, parity would prove little. */
    @Test
    void casesCoverStrictSubsetsAndEmptyResults() {
        List<Integer> sizes = cases()
                .map(a -> expectedIds((UserPreferences) a.get()[2], (int) a.get()[1]).size())
                .toList();

        long strictSubsets = sizes.stream().filter(n -> n > 0 && n < CARS.size()).count();
        long empty = sizes.stream().filter(n -> n == 0).count();
        assertTrue(strictSubsets >= 20, "strict subsets: " + strictSubsets + " " + sizes);
        assertTrue(empty >= 2, "empty results: " + empty + " " + sizes);
    }
}
