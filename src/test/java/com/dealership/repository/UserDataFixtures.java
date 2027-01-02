package com.dealership.repository;

import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.Criterion;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;

import javax.sql.DataSource;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Shared by the user-data repository tests. Made-up people only. */
final class UserDataFixtures {

    /** A well-formed BCrypt hash (made up): $2a$, cost 10, 53 characters of salt and hash. */
    static final String HASH = "$2a$10$" + "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0";

    private UserDataFixtures() {
    }

    /** Every field set; required and preferred sets differ, so a mix-up shows. */
    static UserPreferences everyField() {
        return UserPreferences.builder()
                .budgetMax(new BigDecimal("45000"))
                .requiredBudgetMin(new BigDecimal("10000"))
                .preferredBudgetMin(new BigDecimal("20000.50"))
                .vehicleTypes(Set.of(BodyStyle.SEDAN, BodyStyle.HATCHBACK, BodyStyle.WAGON))
                .minPassengers(4)
                .condition(VehicleCondition.USED)
                .requiredDrivetrains(Set.of(Drivetrain.FWD, Drivetrain.AWD))
                .preferredDrivetrains(Set.of(Drivetrain.AWD))
                .requiredTransmissions(Set.of(Transmission.MANUAL, Transmission.AUTOMATIC))
                .preferredTransmissions(Set.of(Transmission.MANUAL))
                .requiredMinMpg(25)
                .preferredMinMpg(35)
                .requiredMinHorsepower(150)
                .requiredMaxHorsepower(400)
                .preferredMinHorsepower(200)
                .preferredMaxHorsepower(300)
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING)
                .secondaryUseCases(Set.of(VehicleUseCase.TRACK, VehicleUseCase.PROJECT))
                .importance(Criterion.BUDGET, 8)
                .importance(Criterion.PERFORMANCE, 6)
                .importance(Criterion.AFTERMARKET, 0)
                .build();
    }

    /** Only what must be given: a budget and a primary use case; everything else left to its default. */
    static UserPreferences minimal() {
        return UserPreferences.builder()
                .budgetMax(new BigDecimal("30000"))
                .primaryUseCase(VehicleUseCase.HAULING)
                .build();
    }

    /** Every getter equal; amounts compared by value (the database keeps 2 decimals: 45000 comes back 45000.00). */
    static void assertSamePreferences(UserPreferences expected, UserPreferences actual) {
        assertSameAmount(expected.getBudgetMax(), actual.getBudgetMax());
        assertSameAmount(expected.getRequiredBudgetMin(), actual.getRequiredBudgetMin());
        assertSameAmount(expected.getPreferredBudgetMin(), actual.getPreferredBudgetMin());
        assertEquals(expected.getVehicleTypes(), actual.getVehicleTypes(), "vehicleTypes");
        assertEquals(expected.getMinPassengers(), actual.getMinPassengers(), "minPassengers");
        assertEquals(expected.getCondition(), actual.getCondition(), "condition");
        assertEquals(expected.getRequiredDrivetrains(), actual.getRequiredDrivetrains(), "requiredDrivetrains");
        assertEquals(expected.getPreferredDrivetrains(), actual.getPreferredDrivetrains(), "preferredDrivetrains");
        assertEquals(expected.getRequiredTransmissions(), actual.getRequiredTransmissions(), "requiredTransmissions");
        assertEquals(expected.getPreferredTransmissions(), actual.getPreferredTransmissions(),
                "preferredTransmissions");
        assertEquals(expected.getRequiredMinMpg(), actual.getRequiredMinMpg(), "requiredMinMpg");
        assertEquals(expected.getPreferredMinMpg(), actual.getPreferredMinMpg(), "preferredMinMpg");
        assertEquals(expected.getRequiredMinHorsepower(), actual.getRequiredMinHorsepower(), "requiredMinHorsepower");
        assertEquals(expected.getRequiredMaxHorsepower(), actual.getRequiredMaxHorsepower(), "requiredMaxHorsepower");
        assertEquals(expected.getPreferredMinHorsepower(), actual.getPreferredMinHorsepower(),
                "preferredMinHorsepower");
        assertEquals(expected.getPreferredMaxHorsepower(), actual.getPreferredMaxHorsepower(),
                "preferredMaxHorsepower");
        assertEquals(expected.getPrimaryUseCase(), actual.getPrimaryUseCase(), "primaryUseCase");
        assertEquals(expected.getSecondaryUseCases(), actual.getSecondaryUseCases(), "secondaryUseCases");
        assertEquals(expected.getImportance(), actual.getImportance(), "importance");
    }

    private static void assertSameAmount(BigDecimal expected, BigDecimal actual) {
        if (expected == null) {
            assertNull(actual);
        } else {
            assertTrue(actual != null && expected.compareTo(actual) == 0, () -> "expected " + expected + ", was "
                    + actual);
        }
    }

    /**
     * The same database, except that preparing a statement whose SQL starts with {@code sqlStart} fails, as if the
     * server had refused it. Test-only (a {@link Proxy}), so the production code needs no hook.
     */
    static DataSource failingOn(DataSource real, String sqlStart) {
        InvocationHandler dataSource = (proxy, method, args) -> {
            Object result = call(real, method, args);
            return result instanceof Connection conn ? failingConnection(conn, sqlStart) : result;
        };
        return (DataSource) Proxy.newProxyInstance(DataSource.class.getClassLoader(),
                new Class<?>[] {DataSource.class}, dataSource);
    }

    private static Connection failingConnection(Connection real, String sqlStart) {
        InvocationHandler connection = (proxy, method, args) -> {
            if (method.getName().equals("prepareStatement") && ((String) args[0]).startsWith(sqlStart)) {
                throw new SQLException("Injected failure (test): " + sqlStart);
            }
            return call(real, method, args);
        };
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(),
                new Class<?>[] {Connection.class}, connection);
    }

    private static Object call(Object target, java.lang.reflect.Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
