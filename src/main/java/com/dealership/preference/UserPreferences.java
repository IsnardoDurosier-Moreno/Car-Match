package com.dealership.preference;

import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.model.VehicleCondition;

import com.dealership.preference.InvalidPreferencesException.Violation;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the user wants. Each field has exactly one job:
 * <ul>
 *   <li><b>required*</b> fields and the other requirements (pass/fail, enforced by CarFilter):
 *       budgetMax, requiredBudgetMin, vehicleTypes, minPassengers, condition,
 *       requiredDrivetrains, requiredTransmissions, requiredMinMpg,
 *       requiredMinHorsepower, requiredMaxHorsepower.</li>
 *   <li><b>preferred*</b> fields and use cases (affect ranking only, used by RecommendationScorer):
 *       preferredBudgetMin, preferredDrivetrains, preferredTransmissions, preferredMinMpg,
 *       preferredMinHorsepower, preferredMaxHorsepower, primaryUseCase, secondaryUseCases.</li>
 * </ul>
 * A criterion can have both, e.g. "must be at least 20 mpg, ideally 30":
 * requiredMinMpg = 20, preferredMinMpg = 30. Null / empty means "no constraint".
 * <p>
 * <b>importance</b>: how much each {@link Criterion} matters to the user (0-10, 0 = don't care).
 * Only criteria the user actually rated are stored; the scorer uses defaults for the rest.
 * <p>
 * <b>Validation</b> ({@link Builder#build()}): contradictions and meaningless values are rejected with an
 * {@link InvalidPreferencesException} listing every problem (a minimum above its maximum, a budget of 0,
 * a rating of 11). Requests that make sense but match no car, such as "at least 20 seats", are valid:
 * they simply return no recommendations. See ARCHITECTURE.md, "Validation rules".
 */
public class UserPreferences {

    // Budget
    private final BigDecimal budgetMax;
    private final BigDecimal requiredBudgetMin;
    private final BigDecimal preferredBudgetMin;

    // Other requirements
    private final Set<BodyStyle> vehicleTypes;
    private final int minPassengers;
    private final VehicleCondition condition;

    // Drivetrain / transmission
    private final Set<Drivetrain> requiredDrivetrains;
    private final Set<Drivetrain> preferredDrivetrains;
    private final Set<Transmission> requiredTransmissions;
    private final Set<Transmission> preferredTransmissions;

    // Fuel economy
    private final Integer requiredMinMpg;
    private final Integer preferredMinMpg;

    // Horsepower
    private final Integer requiredMinHorsepower;
    private final Integer requiredMaxHorsepower;
    private final Integer preferredMinHorsepower;
    private final Integer preferredMaxHorsepower;

    // Use cases
    private final VehicleUseCase primaryUseCase;
    private final Set<VehicleUseCase> secondaryUseCases;

    // Importance ratings (0-10) the user explicitly gave
    private final Map<Criterion, Integer> importance;

    private UserPreferences(Builder builder) {
        this.budgetMax = builder.budgetMax;
        this.requiredBudgetMin = builder.requiredBudgetMin;
        this.preferredBudgetMin = builder.preferredBudgetMin;
        this.vehicleTypes = copyOf(builder.vehicleTypes);
        this.minPassengers = builder.minPassengers;
        this.condition = builder.condition;
        this.requiredDrivetrains = copyOf(builder.requiredDrivetrains);
        this.preferredDrivetrains = copyOf(builder.preferredDrivetrains);
        this.requiredTransmissions = copyOf(builder.requiredTransmissions);
        this.preferredTransmissions = copyOf(builder.preferredTransmissions);
        this.requiredMinMpg = builder.requiredMinMpg;
        this.preferredMinMpg = builder.preferredMinMpg;
        this.requiredMinHorsepower = builder.requiredMinHorsepower;
        this.requiredMaxHorsepower = builder.requiredMaxHorsepower;
        this.preferredMinHorsepower = builder.preferredMinHorsepower;
        this.preferredMaxHorsepower = builder.preferredMaxHorsepower;
        this.primaryUseCase = builder.primaryUseCase;
        // The primary use case already counts in full; listing it as a secondary too would count it twice.
        Set<VehicleUseCase> secondary = new HashSet<>(copyOf(builder.secondaryUseCases));
        secondary.remove(builder.primaryUseCase);
        this.secondaryUseCases = Collections.unmodifiableSet(secondary);
        this.importance = Collections.unmodifiableMap(new EnumMap<>(builder.importance));
    }

    /** Defensive, unmodifiable copy; null becomes an empty set ("no constraint"). */
    private static <T> Set<T> copyOf(Set<T> source) {
        return source == null
                ? Collections.emptySet()
                : Collections.unmodifiableSet(new HashSet<>(source));
    }

    public BigDecimal getBudgetMax() {
        return budgetMax;
    }

    public BigDecimal getRequiredBudgetMin() {
        return requiredBudgetMin;
    }

    public BigDecimal getPreferredBudgetMin() {
        return preferredBudgetMin;
    }

    public Set<BodyStyle> getVehicleTypes() {
        return vehicleTypes;
    }

    public int getMinPassengers() {
        return minPassengers;
    }

    public VehicleCondition getCondition() {
        return condition;
    }

    public Set<Drivetrain> getRequiredDrivetrains() {
        return requiredDrivetrains;
    }

    public Set<Drivetrain> getPreferredDrivetrains() {
        return preferredDrivetrains;
    }

    public Set<Transmission> getRequiredTransmissions() {
        return requiredTransmissions;
    }

    public Set<Transmission> getPreferredTransmissions() {
        return preferredTransmissions;
    }

    public Integer getRequiredMinMpg() {
        return requiredMinMpg;
    }

    public Integer getPreferredMinMpg() {
        return preferredMinMpg;
    }

    public Integer getRequiredMinHorsepower() {
        return requiredMinHorsepower;
    }

    public Integer getRequiredMaxHorsepower() {
        return requiredMaxHorsepower;
    }

    public Integer getPreferredMinHorsepower() {
        return preferredMinHorsepower;
    }

    public Integer getPreferredMaxHorsepower() {
        return preferredMaxHorsepower;
    }

    public VehicleUseCase getPrimaryUseCase() {
        return primaryUseCase;
    }

    public Set<VehicleUseCase> getSecondaryUseCases() {
        return secondaryUseCases;
    }

    /** The ratings the user explicitly gave. Criteria not in the map were not rated. */
    public Map<Criterion, Integer> getImportance() {
        return importance;
    }

    /**
     * The criteria that can tell cars apart for this user, so they are scored and weighted:
     * <ul>
     *   <li>DRIVETRAIN_TRANSMISSION: only with a preferred drivetrain or transmission
     *       (otherwise every car would get the same score)</li>
     *   <li>PERFORMANCE: only if the user rated it above 0 or set a preferred horsepower range
     *       (so users who never mentioned power aren't scored on it)</li>
     *   <li>everything else: always</li>
     * </ul>
     * This depends only on the preferences, never on a car, so every car is weighted the same way.
     */
    public Set<Criterion> applicableCriteria() {
        return applicableCriteria(preferredDrivetrains, preferredTransmissions,
                preferredMinHorsepower, preferredMaxHorsepower, importance);
    }

    private static Set<Criterion> applicableCriteria(Set<Drivetrain> preferredDrivetrains,
                                                     Set<Transmission> preferredTransmissions,
                                                     Integer preferredMinHorsepower,
                                                     Integer preferredMaxHorsepower,
                                                     Map<Criterion, Integer> importance) {
        Set<Criterion> applicable = java.util.EnumSet.allOf(Criterion.class);

        boolean hasDrivetrainOrTransmissionPref = (preferredDrivetrains != null && !preferredDrivetrains.isEmpty())
                || (preferredTransmissions != null && !preferredTransmissions.isEmpty());
        if (!hasDrivetrainOrTransmissionPref) {
            applicable.remove(Criterion.DRIVETRAIN_TRANSMISSION);
        }

        boolean hasHorsepowerPref = preferredMinHorsepower != null || preferredMaxHorsepower != null;
        boolean ratedPerformance = importance.getOrDefault(Criterion.PERFORMANCE, 0) > 0;
        if (!hasHorsepowerPref && !ratedPerformance) {
            applicable.remove(Criterion.PERFORMANCE);
        }
        return applicable;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static class Builder {
        private BigDecimal budgetMax;
        private BigDecimal requiredBudgetMin;
        private BigDecimal preferredBudgetMin;
        private Set<BodyStyle> vehicleTypes;
        private int minPassengers = 2;
        private VehicleCondition condition = VehicleCondition.EITHER;
        private Set<Drivetrain> requiredDrivetrains;
        private Set<Drivetrain> preferredDrivetrains;
        private Set<Transmission> requiredTransmissions;
        private Set<Transmission> preferredTransmissions;
        private Integer requiredMinMpg;
        private Integer preferredMinMpg;
        private Integer requiredMinHorsepower;
        private Integer requiredMaxHorsepower;
        private Integer preferredMinHorsepower;
        private Integer preferredMaxHorsepower;
        private VehicleUseCase primaryUseCase;
        private Set<VehicleUseCase> secondaryUseCases;
        private final Map<Criterion, Integer> importance = new EnumMap<>(Criterion.class);
        private final Map<Criterion, Integer> invalidRatings = new EnumMap<>(Criterion.class);

        /**
         * How important a criterion is, from 0 (don't care) to 10 (most important).
         * Calling it again for the same criterion replaces the earlier rating.
         */
        public Builder importance(Criterion criterion, int rating) {
            if (criterion == null) {
                throw new IllegalArgumentException("Criterion is required");
            }
            // An out-of-range rating is user input, so it is reported by build() with every other problem.
            // (A null criterion is a programming error and still fails right here.)
            if (rating < 0 || rating > 10) {
                invalidRatings.put(criterion, rating);
                importance.remove(criterion);
            } else {
                importance.put(criterion, rating);
                invalidRatings.remove(criterion);
            }
            return this;
        }

        public Builder budgetMax(BigDecimal budgetMax) {
            this.budgetMax = budgetMax;
            return this;
        }

        public Builder requiredBudgetMin(BigDecimal requiredBudgetMin) {
            this.requiredBudgetMin = requiredBudgetMin;
            return this;
        }

        public Builder preferredBudgetMin(BigDecimal preferredBudgetMin) {
            this.preferredBudgetMin = preferredBudgetMin;
            return this;
        }

        public Builder vehicleTypes(Set<BodyStyle> vehicleTypes) {
            this.vehicleTypes = vehicleTypes;
            return this;
        }

        public Builder minPassengers(int minPassengers) {
            this.minPassengers = minPassengers;
            return this;
        }

        public Builder condition(VehicleCondition condition) {
            this.condition = condition;
            return this;
        }

        public Builder requiredDrivetrains(Set<Drivetrain> requiredDrivetrains) {
            this.requiredDrivetrains = requiredDrivetrains;
            return this;
        }

        public Builder preferredDrivetrains(Set<Drivetrain> preferredDrivetrains) {
            this.preferredDrivetrains = preferredDrivetrains;
            return this;
        }

        public Builder requiredTransmissions(Set<Transmission> requiredTransmissions) {
            this.requiredTransmissions = requiredTransmissions;
            return this;
        }

        public Builder preferredTransmissions(Set<Transmission> preferredTransmissions) {
            this.preferredTransmissions = preferredTransmissions;
            return this;
        }

        public Builder requiredMinMpg(Integer requiredMinMpg) {
            this.requiredMinMpg = requiredMinMpg;
            return this;
        }

        public Builder preferredMinMpg(Integer preferredMinMpg) {
            this.preferredMinMpg = preferredMinMpg;
            return this;
        }

        public Builder requiredMinHorsepower(Integer requiredMinHorsepower) {
            this.requiredMinHorsepower = requiredMinHorsepower;
            return this;
        }

        public Builder requiredMaxHorsepower(Integer requiredMaxHorsepower) {
            this.requiredMaxHorsepower = requiredMaxHorsepower;
            return this;
        }

        public Builder preferredMinHorsepower(Integer preferredMinHorsepower) {
            this.preferredMinHorsepower = preferredMinHorsepower;
            return this;
        }

        public Builder preferredMaxHorsepower(Integer preferredMaxHorsepower) {
            this.preferredMaxHorsepower = preferredMaxHorsepower;
            return this;
        }

        public Builder primaryUseCase(VehicleUseCase primaryUseCase) {
            this.primaryUseCase = primaryUseCase;
            return this;
        }

        public Builder secondaryUseCases(Set<VehicleUseCase> secondaryUseCases) {
            this.secondaryUseCases = secondaryUseCases;
            return this;
        }

        /**
         * Checks every rule and builds the preferences.
         *
         * @throws InvalidPreferencesException listing every broken rule, in field order
         */
        public UserPreferences build() {
            List<Violation> violations = validate();
            if (!violations.isEmpty()) {
                throw new InvalidPreferencesException(violations);
            }
            return new UserPreferences(this);
        }

        private List<Violation> validate() {
            List<Violation> v = new ArrayList<>();

            // Budget: the maximum is required and positive; each minimum is 0 or more and at most the maximum.
            boolean maxValid = false;
            if (budgetMax == null) {
                v.add(new Violation("budgetMax", "is required"));
            } else if (budgetMax.signum() <= 0) {
                v.add(new Violation("budgetMax", "must be greater than 0"));
            } else {
                maxValid = true;
            }
            checkBudgetMin(v, "requiredBudgetMin", requiredBudgetMin, maxValid);
            checkBudgetMin(v, "preferredBudgetMin", preferredBudgetMin, maxValid);

            checkNoEmptyValues(v, "vehicleTypes", vehicleTypes);
            if (minPassengers < 1) {
                v.add(new Violation("minPassengers", "must be at least 1"));
            }
            if (condition == null) {
                v.add(new Violation("condition", "is required"));
            }
            checkNoEmptyValues(v, "requiredDrivetrains", requiredDrivetrains);
            checkNoEmptyValues(v, "preferredDrivetrains", preferredDrivetrains);
            checkNoEmptyValues(v, "requiredTransmissions", requiredTransmissions);
            checkNoEmptyValues(v, "preferredTransmissions", preferredTransmissions);

            checkPositive(v, "requiredMinMpg", requiredMinMpg);
            checkPositive(v, "preferredMinMpg", preferredMinMpg);

            checkRange(v, "requiredMinHorsepower", requiredMinHorsepower, "requiredMaxHorsepower", requiredMaxHorsepower);
            checkRange(v, "preferredMinHorsepower", preferredMinHorsepower, "preferredMaxHorsepower", preferredMaxHorsepower);

            if (primaryUseCase == null) {
                v.add(new Violation("primaryUseCase", "is required"));
            }
            checkNoEmptyValues(v, "secondaryUseCases", secondaryUseCases);

            invalidRatings.forEach((criterion, rating) ->
                    v.add(new Violation("importance." + criterion, "must be 0-10, was " + rating)));
            checkSomethingCounts(v);
            return v;
        }

        /**
         * A user who explicitly rated every criterion that could count as 0 has said nothing matters, so no match
         * can be calculated. That is reported instead of quietly replacing the zeros with default ratings: an
         * explicit 0 is never overridden. (Unrated criteria use the defaults, so they always count.)
         */
        private void checkSomethingCounts(List<Violation> v) {
            if (!invalidRatings.isEmpty()) {
                return;     // already reported; the ratings are incomplete
            }
            Set<Criterion> applicable = applicableCriteria(preferredDrivetrains, preferredTransmissions,
                    preferredMinHorsepower, preferredMaxHorsepower, importance);
            boolean allExplicitlyZero = applicable.stream()
                    .allMatch(criterion -> Integer.valueOf(0).equals(importance.get(criterion)));
            if (allExplicitlyZero) {
                v.add(new Violation("importance",
                        "at least one criterion that counts must be rated above 0 (every one was rated 0: "
                                + applicable + ")"));
            }
        }

        private void checkBudgetMin(List<Violation> v, String field, BigDecimal min, boolean maxValid) {
            if (min == null) {
                return;
            }
            if (min.signum() < 0) {
                v.add(new Violation(field, "must be 0 or more"));
            } else if (maxValid && min.compareTo(budgetMax) > 0) {
                v.add(new Violation(field, "must be at most budgetMax (" + budgetMax.toPlainString() + ")"));
            }
        }

        private static void checkPositive(List<Violation> v, String field, Integer value) {
            if (value != null && value <= 0) {
                v.add(new Violation(field, "must be greater than 0"));
            }
        }

        /** Both ends positive, and the minimum at most the maximum when both are set. */
        private static void checkRange(List<Violation> v, String minField, Integer min,
                                       String maxField, Integer max) {
            checkPositive(v, minField, min);
            checkPositive(v, maxField, max);
            if (min != null && max != null && min > 0 && max > 0 && min > max) {
                v.add(new Violation(minField, "must be at most " + maxField + " (" + max + ")"));
            }
        }

        // A JSON list like [null] would otherwise reach the filter (and the SQL) as a null element.
        private static void checkNoEmptyValues(List<Violation> v, String field, Set<?> values) {
            if (values != null && values.stream().anyMatch(java.util.Objects::isNull)) {
                v.add(new Violation(field, "must not contain empty values"));
            }
        }
    }
}
