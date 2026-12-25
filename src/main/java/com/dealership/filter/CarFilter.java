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

    private boolean passesBudget(Car car, UserPreferences prefs) {
        BigDecimal price = getEffectivePrice(car);
        return price.compareTo(prefs.getBudgetMin()) >= 0
                && price.compareTo(prefs.getBudgetMax()) <= 0;
    }

    // Price follows what the car actually is, not what the user asked for:
    // a new car can't be bought at its used value.
    private BigDecimal getEffectivePrice(Car car) {
        return car.isNewModelYear(currentYear) ? car.getMsrp() : car.getUsedMarketValue();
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

    private boolean passesDrivetrain(Car car, UserPreferences prefs) {
        if (prefs.getPreferredDrivetrains().isEmpty()) {
            return true;
        }
        return prefs.getPreferredDrivetrains().contains(car.getDrivetrain());
    }

    private boolean passesTransmission(Car car, UserPreferences prefs) {
        if (prefs.getPreferredTransmissions().isEmpty()) {
            return true;
        }
        return prefs.getPreferredTransmissions().contains(car.getTransmission());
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
