package com.dealership.repository;

import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;
import com.dealership.repository.JdbcCarRepository.MatchingQuery;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks the SQL text JdbcCarRepository builds, without a database. The key property for safety:
 * a user's values only ever appear in the parameter list, never in the SQL text.
 */
class MatchingQueryTest {

    private static UserPreferences.Builder base() {
        return UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(40000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING);
    }

    private static long placeholders(String sql) {
        return sql.chars().filter(c -> c == '?').count();
    }

    @Test
    void onlyBudgetAndPassengersApplyWhenNothingElseIsSet() {
        MatchingQuery query = JdbcCarRepository.buildMatchingQuery(base().build(), 2026);

        // budget max (year + amount) and minimum passengers
        assertEquals(List.of(2026, new BigDecimal("40000"), 2), query.params());
        assertEquals(3, placeholders(query.sql()));
        assertFalse(query.sql().contains("ANY("), "empty sets must not add a condition");
        assertFalse(query.sql().contains("my.year <"), "EITHER must not add a condition");
    }

    @Test
    void everyRequirementAddsItsConditionAndValues() {
        UserPreferences prefs = base()
                .requiredBudgetMin(BigDecimal.valueOf(15000))
                .vehicleTypes(Set.of(BodyStyle.SUV, BodyStyle.SEDAN))
                .minPassengers(5)
                .requiredMinMpg(28)
                .requiredMinHorsepower(150)
                .requiredMaxHorsepower(300)
                .requiredDrivetrains(Set.of(Drivetrain.AWD))
                .requiredTransmissions(Set.of(Transmission.CVT, Transmission.AUTOMATIC))
                .condition(VehicleCondition.USED)
                .build();

        MatchingQuery query = JdbcCarRepository.buildMatchingQuery(prefs, 2025);

        assertEquals(placeholders(query.sql()), query.params().size(), "one value per placeholder");
        assertTrue(query.sql().contains("t.body_style = ANY(?)"));
        assertTrue(query.sql().contains("(cs.mpg_city + cs.mpg_highway) / 2 >= ?"));
        assertTrue(query.sql().contains("my.year < ?"));
        assertArrayEquals(new String[] {"SEDAN", "SUV"}, (String[]) query.params().get(4));
        assertArrayEquals(new String[] {"AUTOMATIC", "CVT"}, (String[]) query.params().get(10));
    }

    @Test
    void userValuesNeverAppearInTheSqlText() {
        UserPreferences prefs = base()
                .budgetMax(BigDecimal.valueOf(987654))
                .requiredBudgetMin(BigDecimal.valueOf(123456))
                .minPassengers(7)
                .requiredMinMpg(37)
                .requiredMinHorsepower(271)
                .requiredMaxHorsepower(349)
                .requiredDrivetrains(Set.of(Drivetrain.FOUR_WD))
                .requiredTransmissions(Set.of(Transmission.DCT))
                .vehicleTypes(Set.of(BodyStyle.CONVERTIBLE))
                .condition(VehicleCondition.NEW)
                .build();

        String sql = JdbcCarRepository.buildMatchingQuery(prefs, 2031).sql();

        for (String value : List.of("987654", "123456", "37", "271", "349", "2031",
                "'FOUR_WD'", "'DCT'", "'CONVERTIBLE'")) {
            assertFalse(sql.contains(value), () -> value + " leaked into the SQL text:\n" + sql);
        }
    }

    @Test
    void sameRequirementsGiveTheSameSqlText() {
        // Different values, same requirements set: the database can reuse one query plan.
        String a = JdbcCarRepository.buildMatchingQuery(base().requiredMinMpg(20).build(), 2026).sql();
        String b = JdbcCarRepository.buildMatchingQuery(
                base().budgetMax(BigDecimal.ONE).requiredMinMpg(45).build(), 2024).sql();

        assertEquals(a, b);
    }

    @Test
    void sqlIsOrderedById() {
        String sql = JdbcCarRepository.buildMatchingQuery(base().build(), 2026).sql();
        assertTrue(sql.endsWith("ORDER BY t.public_id COLLATE \"C\""), sql);
    }

    @Test
    void enumSetsAreSentSorted() {
        Object param = JdbcCarRepository.buildMatchingQuery(
                base().requiredDrivetrains(Set.of(Drivetrain.RWD, Drivetrain.AWD, Drivetrain.FWD)).build(), 2026)
                .params().get(3);
        assertEquals(List.of("AWD", "FWD", "RWD"), Arrays.asList((String[]) param));
    }
}
