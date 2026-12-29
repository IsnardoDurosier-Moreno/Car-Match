package com.dealership.repository;

import com.dealership.filter.CarFilter;
import com.dealership.model.Car;
import com.dealership.preference.UserPreferences;

import java.util.List;
import java.util.Optional;

/**
 * Where catalogue entries come from. Every implementation must behave the same way, so the engine
 * gives identical results whichever one it is given (checked by RepositoryParityTest).
 */
public interface CarRepository {

    /** Every car, ordered by id ("c001", "c002", ...), so results and tie order are deterministic. */
    List<Car> findAll();

    /** The car with this public id, or empty for an unknown, blank, or malformed id. Never throws for bad input. */
    Optional<Car> findById(String id);

    /**
     * The cars that meet the user's hard requirements: exactly the cars of {@link #findAll()} that
     * {@code new CarFilter(currentYear).passes(car, prefs)} accepts, in the same id order.
     * <p>
     * This default filters in Java. A database implementation should override it to filter in SQL,
     * so only matching rows leave the database (checked by SqlFilterParityTest).
     *
     * @param currentYear the year for the new-vs-used rule; pass the same year the engine's CarFilter uses
     */
    default List<Car> findMatching(UserPreferences prefs, int currentYear) {
        CarFilter filter = new CarFilter(currentYear);
        return findAll().stream()
                .filter(car -> filter.passes(car, prefs))
                .toList();
    }

    /**
     * The cars left out only because the user requires a minimum MPG and their MPG is unknown: exactly the cars of
     * {@link #findAll()} that {@code new CarFilter(currentYear).excludedForUnverifiedMpg(car, prefs)} accepts, in id
     * order. Empty when no minimum MPG is required. These are reported to the user with a reason.
     */
    default List<Car> findUnverifiedMpg(UserPreferences prefs, int currentYear) {
        CarFilter filter = new CarFilter(currentYear);
        return findAll().stream()
                .filter(car -> filter.excludedForUnverifiedMpg(car, prefs))
                .toList();
    }
}
