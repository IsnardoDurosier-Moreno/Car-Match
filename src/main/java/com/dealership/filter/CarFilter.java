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

    public boolean passes(Car car, UserPreferences prefs) {
        return passesBudget(car, prefs)
                && passesBodyStyle(car, prefs)
                && passesPassengers(car, prefs)
                && passesMpg(car, prefs)
                && passesHorsepower(car, prefs)
                && passesDrivetrain(car, prefs)
                && passesTransmission(car, prefs)
                && passesCondition(car, prefs);
    }

    // Only the maximum is a requirement. budgetMin is a preference handled by the scorer:
    // a car cheaper than the user's minimum is still affordable, just ranked lower.
    private boolean passesBudget(Car car, UserPreferences prefs) {
        BigDecimal price = car.getEffectivePrice(currentYear);
        return price.compareTo(prefs.getBudgetMax()) <= 0;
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

    private boolean passesMpg(Car car, UserPreferences prefs) {
        if (prefs.getMinMpg() == null) {
            return true;
        }
        return car.getMpgCombined() >= prefs.getMinMpg();
    }

    private boolean passesHorsepower(Car car, UserPreferences prefs) {
        if (prefs.getMinHorsepower() != null && car.getHorsepower() < prefs.getMinHorsepower()) {
            return false;
        }
        if (prefs.getMaxHorsepower() != null && car.getHorsepower() > prefs.getMaxHorsepower()) {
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
