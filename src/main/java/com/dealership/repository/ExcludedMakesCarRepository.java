package com.dealership.repository;

import com.dealership.model.Car;
import com.dealership.preference.UserPreferences;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Decorator: wraps any CarRepository and hides cars whose make is excluded
 * (see DealershipPolicy). Callers use it exactly like any other CarRepository,
 * so every route to a car (recommendations, car details) gets the rule for free,
 * whether the data comes from memory or the database.
 */
public class ExcludedMakesCarRepository implements CarRepository {

    private final CarRepository delegate;
    private final Set<String> excludedMakes; // stored lower-case for case-insensitive matching

    public ExcludedMakesCarRepository(CarRepository delegate, Set<String> excludedMakes) {
        this.delegate = delegate;
        this.excludedMakes = excludedMakes.stream()
                .map(make -> make.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public List<Car> findAll() {
        return delegate.findAll().stream()
                .filter(this::isAllowed)
                .toList();
    }

    // Delegates, so a database underneath still filters in SQL; the excluded makes are then removed here.
    @Override
    public List<Car> findMatching(UserPreferences prefs, int currentYear) {
        return delegate.findMatching(prefs, currentYear).stream()
                .filter(this::isAllowed)
                .toList();
    }

    // Cars the policy hides are never reported as excluded for another reason either.
    @Override
    public List<Car> findUnverifiedMpg(UserPreferences prefs, int currentYear) {
        return delegate.findUnverifiedMpg(prefs, currentYear).stream()
                .filter(this::isAllowed)
                .toList();
    }

    @Override
    public Optional<Car> findById(String id) {
        return delegate.findById(id).filter(this::isAllowed);
    }

    private boolean isAllowed(Car car) {
        return car.getMake() == null
                || !excludedMakes.contains(car.getMake().toLowerCase(Locale.ROOT));
    }
}
