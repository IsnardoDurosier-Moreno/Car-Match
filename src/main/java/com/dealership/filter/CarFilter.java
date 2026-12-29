package com.dealership.filter;

import com.dealership.model.Car;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.UserPreferences;

import java.math.BigDecimal;
import java.time.Year;

public class CarFilter {

    private final int currentYear;

    /** Production use: evaluates cars against the real current year. */
    public CarFilter() {
        this(Year.now().getValue());
    }

    /** Tests (or callers) can fix the year so results don't change over time. */
    public CarFilter(int currentYear) {
        this.currentYear = currentYear;
    }

    /** The year used for the new-vs-used rule; repositories that filter in SQL must use the same one. */
    public int currentYear() {
        return currentYear;
    }

    public boolean passes(Car car, UserPreferences prefs) {
        return passesMpg(car, prefs) && passesAllButMpg(car, prefs);
    }

    /**
     * Whether the car is excluded only because the user requires a minimum MPG and the car's MPG is unknown: it
     * meets every other requirement. These cars are reported with a reason (see {@link
     * com.dealership.model.Exclusion}), not silently dropped. A car whose known MPG is too low is not one of them.
     */
    public boolean excludedForUnverifiedMpg(Car car, UserPreferences prefs) {
        return prefs.getRequiredMinMpg() != null && car.getMpgAverage() == null && passesAllButMpg(car, prefs);
    }

    private boolean passesAllButMpg(Car car, UserPreferences prefs) {
        return passesBudget(car, prefs)
                && passesBodyStyle(car, prefs)
                && passesPassengers(car, prefs)
                && passesHorsepower(car, prefs)
                && passesDrivetrain(car, prefs)
                && passesTransmission(car, prefs)
                && passesCondition(car, prefs);
    }

    // budgetMax is always a requirement; requiredBudgetMin only if the user set one.
    // (preferredBudgetMin is handled by the scorer.)
    private boolean passesBudget(Car car, UserPreferences prefs) {
        BigDecimal price = car.getEffectivePrice(currentYear);
        if (price.compareTo(prefs.getBudgetMax()) > 0) {
            return false;
        }
        BigDecimal requiredMin = prefs.getRequiredBudgetMin();
        return requiredMin == null || price.compareTo(requiredMin) >= 0;
    }

    private boolean passesBodyStyle(Car car, UserPreferences prefs) {
        if (prefs.getVehicleTypes().isEmpty()) {
            return true;
        }
        return prefs.getVehicleTypes().contains(car.getBodyStyle());
    }

    private boolean passesPassengers(Car car, UserPreferences prefs) {
        return car.getSeatingCapacity() >= prefs.getMinPassengers();
    }

    // Unknown MPG never meets a minimum: it is not 0, and it is not assumed to be enough (owner, 2026-12-28).
    private boolean passesMpg(Car car, UserPreferences prefs) {
        Integer requiredMin = prefs.getRequiredMinMpg();
        if (requiredMin == null) {
            return true;
        }
        Integer mpg = car.getMpgAverage();
        return mpg != null && mpg >= requiredMin;
    }

    private boolean passesHorsepower(Car car, UserPreferences prefs) {
        Integer requiredMin = prefs.getRequiredMinHorsepower();
        Integer requiredMax = prefs.getRequiredMaxHorsepower();
        if (requiredMin != null && car.getHorsepower() < requiredMin) {
            return false;
        }
        if (requiredMax != null && car.getHorsepower() > requiredMax) {
            return false;
        }
        return true;
    }

    // Only *required* drivetrains/transmissions filter. Preferred ones are scored, not filtered.
    private boolean passesDrivetrain(Car car, UserPreferences prefs) {
        if (prefs.getRequiredDrivetrains().isEmpty()) {
            return true;
        }
        return prefs.getRequiredDrivetrains().contains(car.getDrivetrain());
    }

    private boolean passesTransmission(Car car, UserPreferences prefs) {
        if (prefs.getRequiredTransmissions().isEmpty()) {
            return true;
        }
        return prefs.getRequiredTransmissions().contains(car.getTransmission());
    }

    private boolean passesCondition(Car car, UserPreferences prefs) {
        VehicleCondition condition = prefs.getCondition();
        if (condition == VehicleCondition.EITHER) {
            return true;
        }
        if (condition == VehicleCondition.NEW) {
            return car.isNewModelYear(currentYear);
        }
        return !car.isNewModelYear(currentYear);
    }
}
