package com.dealership.preference;

import com.dealership.model.Drivetrain;
import com.dealership.preference.InvalidPreferencesException.Violation;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserPreferencesTest {

    private UserPreferences.Builder minimalBuilder() {
        return UserPreferences.builder()
                .budgetMax(BigDecimal.valueOf(30000))
                .primaryUseCase(VehicleUseCase.DAILY_DRIVING);
    }

    private static BigDecimal usd(long amount) {
        return BigDecimal.valueOf(amount);
    }

    /** The violations build() reports, as "field message" strings. */
    private static List<String> violations(UserPreferences.Builder builder) {
        InvalidPreferencesException e = assertThrows(InvalidPreferencesException.class, builder::build);
        return e.violations().stream().map(Violation::toString).toList();
    }

    // --- Importance ratings ---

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
        assertEquals(List.of("importance.PERFORMANCE must be 0-10, was 11"),
                violations(minimalBuilder().importance(Criterion.PERFORMANCE, 11)));
    }

    @Test
    void rejectsNegativeRating() {
        assertEquals(List.of("importance.PERFORMANCE must be 0-10, was -1"),
                violations(minimalBuilder().importance(Criterion.PERFORMANCE, -1)));
    }

    @Test
    void aLaterValidRatingReplacesAnInvalidOne() {
        UserPreferences prefs = minimalBuilder()
                .importance(Criterion.PERFORMANCE, 11)
                .importance(Criterion.PERFORMANCE, 7)
                .build();

        assertEquals(7, prefs.getImportance().get(Criterion.PERFORMANCE));
    }

    @Test
    void nullCriterionIsAProgrammingErrorAndFailsImmediately() {
        assertThrows(IllegalArgumentException.class, () -> minimalBuilder().importance(null, 5));
    }

    // --- Budget (issue #14) ---

    @Test
    void budgetMaxIsRequired() {
        assertEquals(List.of("budgetMax is required"),
                violations(UserPreferences.builder().primaryUseCase(VehicleUseCase.DAILY_DRIVING)));
    }

    @Test
    void budgetMaxMustBePositive() {
        assertEquals(List.of("budgetMax must be greater than 0"), violations(minimalBuilder().budgetMax(usd(0))));
        assertEquals(List.of("budgetMax must be greater than 0"), violations(minimalBuilder().budgetMax(usd(-5))));
    }

    @Test
    void budgetMinimumsMustNotExceedTheMaximum() {
        assertEquals(List.of(
                        "requiredBudgetMin must be at most budgetMax (30000)",
                        "preferredBudgetMin must be at most budgetMax (30000)"),
                violations(minimalBuilder().requiredBudgetMin(usd(50000)).preferredBudgetMin(usd(30001))));
    }

    @Test
    void budgetMinimumMayEqualTheMaximum() {
        assertDoesNotThrow(() -> minimalBuilder().requiredBudgetMin(usd(30000)).preferredBudgetMin(usd(30000)).build());
    }

    @Test
    void budgetMinimumsMustNotBeNegative() {
        assertEquals(List.of("requiredBudgetMin must be 0 or more"),
                violations(minimalBuilder().requiredBudgetMin(usd(-1))));
    }

    @Test
    void minimumIsNotComparedWithAnInvalidMaximum() {
        // Only the real problem is reported, not a second, confusing "must be at most budgetMax (-5)".
        assertEquals(List.of("budgetMax must be greater than 0"),
                violations(minimalBuilder().budgetMax(usd(-5)).preferredBudgetMin(usd(1000))));
    }

    // --- Ranges and counts ---

    @Test
    void horsepowerMinimumsMustNotExceedTheirMaximums() {
        assertEquals(List.of(
                        "requiredMinHorsepower must be at most requiredMaxHorsepower (200)",
                        "preferredMinHorsepower must be at most preferredMaxHorsepower (300)"),
                violations(minimalBuilder()
                        .requiredMinHorsepower(400).requiredMaxHorsepower(200)
                        .preferredMinHorsepower(301).preferredMaxHorsepower(300)));
    }

    @Test
    void horsepowerRangeMayBeASingleValue() {
        assertDoesNotThrow(() -> minimalBuilder().requiredMinHorsepower(300).requiredMaxHorsepower(300).build());
    }

    @Test
    void horsepowerAndMpgMustBePositive() {
        assertEquals(List.of(
                        "requiredMinMpg must be greater than 0",
                        "preferredMinMpg must be greater than 0",
                        "requiredMinHorsepower must be greater than 0",
                        "preferredMaxHorsepower must be greater than 0"),
                violations(minimalBuilder()
                        .requiredMinMpg(0).preferredMinMpg(-3)
                        .requiredMinHorsepower(0).preferredMaxHorsepower(-100)));
    }

    @Test
    void atLeastOnePassenger() {
        assertEquals(List.of("minPassengers must be at least 1"), violations(minimalBuilder().minPassengers(0)));
    }

    @Test
    void impossibleButSensibleRequestsAreValid() {
        // No car seats 20, but the question makes sense: the answer is simply "no cars", not an error.
        assertDoesNotThrow(() -> minimalBuilder().minPassengers(20).requiredMinHorsepower(2000).build());
    }

    @Test
    void primaryUseCaseAndConditionAreRequired() {
        assertEquals(List.of("condition is required", "primaryUseCase is required"),
                violations(UserPreferences.builder().budgetMax(usd(30000)).condition(null)));
    }

    @Test
    void setsMustNotContainEmptyValues() {
        Set<Drivetrain> withNull = new HashSet<>(Arrays.asList(Drivetrain.AWD, null)); // e.g. JSON [ "AWD", null ]
        assertEquals(List.of("requiredDrivetrains must not contain empty values"),
                violations(minimalBuilder().requiredDrivetrains(withNull)));
    }

    // --- Reporting ---

    @Test
    void reportsEveryProblemAtOnceInFieldOrder() {
        assertEquals(List.of(
                        "budgetMax must be greater than 0",
                        "minPassengers must be at least 1",
                        "requiredMinHorsepower must be at most requiredMaxHorsepower (100)",
                        "primaryUseCase is required",
                        "importance.BUDGET must be 0-10, was 42"),
                violations(UserPreferences.builder()
                        .budgetMax(usd(0))
                        .minPassengers(0)
                        .requiredMinHorsepower(200).requiredMaxHorsepower(100)
                        .importance(Criterion.BUDGET, 42)));
    }

    @Test
    void isAnIllegalArgumentExceptionWithAReadableMessage() {
        InvalidPreferencesException e = assertThrows(InvalidPreferencesException.class,
                () -> minimalBuilder().minPassengers(0).requiredMinMpg(-1).build());

        assertInstanceOf(IllegalArgumentException.class, e);
        assertEquals("Invalid preferences: minPassengers must be at least 1; requiredMinMpg must be greater than 0",
                e.getMessage());
    }

    // --- Cleanup ---

    @Test
    void primaryUseCaseIsRemovedFromSecondaryUseCases() {
        UserPreferences prefs = minimalBuilder()
                .secondaryUseCases(Set.of(VehicleUseCase.DAILY_DRIVING, VehicleUseCase.HAULING))
                .build();

        assertEquals(Set.of(VehicleUseCase.HAULING), prefs.getSecondaryUseCases());
    }

    /** Every criterion rated 0 explicitly. */
    private static UserPreferences.Builder allZero(UserPreferences.Builder builder) {
        for (Criterion criterion : Criterion.values()) {
            builder.importance(criterion, 0);
        }
        return builder;
    }

    @Test
    void rejectsEveryApplicableCriterionExplicitlyRatedZero() {
        List<String> problems = violations(allZero(minimalBuilder()));

        assertEquals(1, problems.size());
        assertTrue(problems.get(0).startsWith("importance at least one criterion that counts must be rated above 0"),
                problems.get(0));
    }

    @Test
    void oneCriterionAboveZeroIsEnough() {
        UserPreferences prefs = allZero(minimalBuilder()).importance(Criterion.RELIABILITY, 10).build();

        assertEquals(0, prefs.getImportance().get(Criterion.BUDGET), "the explicit 0 is kept");
    }

    @Test
    void anUnratedApplicableCriterionUsesItsDefaultSoItCounts() {
        // Everything rated 0 except BUDGET, which is left unrated: it keeps its default (8), so something counts.
        UserPreferences.Builder partly = minimalBuilder();
        for (Criterion criterion : Criterion.values()) {
            if (criterion != Criterion.BUDGET) {
                partly.importance(criterion, 0);
            }
        }
        assertTrue(partly.build().getImportance().get(Criterion.BUDGET) == null, "BUDGET stays unrated");
    }

    @Test
    void ratingsOnCriteriaThatDoNotCountAreIgnoredForThisRule() {
        // Drivetrain only counts with a drivetrain or transmission preference; rating it does not make it count.
        UserPreferences.Builder builder = allZero(minimalBuilder()).importance(Criterion.DRIVETRAIN_TRANSMISSION, 10);
        assertEquals(1, violations(builder).size());
    }

    @Test
    void applicabilityDependsOnlyOnThePreferences() {
        UserPreferences prefs = minimalBuilder().preferredMinHorsepower(200).build();

        assertTrue(prefs.applicableCriteria().contains(Criterion.PERFORMANCE));
        assertTrue(!prefs.applicableCriteria().contains(Criterion.DRIVETRAIN_TRANSMISSION));
    }
}
