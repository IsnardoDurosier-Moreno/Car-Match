package com.dealership.repository;

import com.dealership.model.Car;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

public class InMemoryCarRepository implements CarRepository {

    private final Map<String, Car> carsById;

    public InMemoryCarRepository() {
        this(CarSeedData.createSeedCars());
    }

    public InMemoryCarRepository(List<Car> cars) {
        // LinkedHashMap keeps the input order (cars.csv order), so findAll() and tie order are deterministic.
        this.carsById = cars.stream().collect(Collectors.toMap(
                Car::getId, Function.identity(),
                (a, b) -> { throw new IllegalArgumentException("Duplicate car id: " + a.getId()); },
                LinkedHashMap::new));
    }

    @Override
    public List<Car> findAll() {
        return List.copyOf(carsById.values());
    }

    @Override
    public Optional<Car> findById(String id) {
        return Optional.ofNullable(carsById.get(id));
    }
}
