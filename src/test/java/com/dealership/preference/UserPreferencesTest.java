package com.dealership.preference;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserPreferencesTest {

    private UserPreferences.Builder minimalBuilder() {
        return UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING);
    }

    @Test
    void storesOnlyTheRatingsTheUserGave() {
        UserPreferences prefs = minimalBuilder()
                .importance(Criterion.PERFORMANCE, 9)
                .build();

        assertEquals(1, prefs.getImportance().size());
        assertEquals(9, prefs.getImportance().get(Criterion.PERFORMANCE));
    }

    @Test
    void noRatingsMeansEmptyImportance() {
        assertTrue(minimalBuilder().build().getImportance().isEmpty());
    }

    @Test
    void acceptsTheBoundaryRatings() {
        UserPreferences prefs = minimalBuilder()
                .importance(Criterion.BUDGET, 0)
                .importance(Criterion.RELIABILITY, 10)
                .build();

        assertEquals(0, prefs.getImportance().get(Criterion.BUDGET));
        assertEquals(10, prefs.getImportance().get(Criterion.RELIABILITY));
    }

    @Test
    void rejectsRatingAboveTen() {
        assertThrows(IllegalArgumentException.class,
                () -> minimalBuilder().importance(Criterion.PERFORMANCE, 11));
    }

    @Test
    void rejectsNegativeRating() {
        assertThrows(IllegalArgumentException.class,
                () -> minimalBuilder().importance(Criterion.PERFORMANCE, -1));
    }
}
