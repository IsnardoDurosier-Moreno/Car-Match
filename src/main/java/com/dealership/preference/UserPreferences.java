package com.dealership.preference;

import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.model.VehicleCondition;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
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
        this.secondaryUseCases = copyOf(builder.secondaryUseCases);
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

        /**
         * How important a criterion is, from 0 (don't care) to 10 (most important).
         * Calling it again for the same criterion replaces the earlier rating.
         */
        public Builder importance(Criterion criterion, int rating) {
            if (criterion == null) {
                throw new IllegalArgumentException("Criterion is required");
            }
            if (rating < 0 || rating > 10) {
                throw new IllegalArgumentException(
                        "Importance for " + criterion + " must be 0-10, was " + rating);
            }
            importance.put(criterion, rating);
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

        public UserPreferences build() {
            if (budgetMax == null) {
                throw new IllegalStateException("Budget max is required");
            }
            if (primaryUseCase == null) {
                throw new IllegalStateException("Primary use case is required");
            }
            return new UserPreferences(this);
        }
    }
}
