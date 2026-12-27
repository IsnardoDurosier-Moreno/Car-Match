package com.dealership.repository;

import com.dealership.model.Car;

import java.util.Comparator;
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
        // Sorted by id into a LinkedHashMap, so findAll() returns cars ordered by id (the CarRepository contract).
        this.carsById = cars.stream().sorted(Comparator.comparing(Car::getId)).collect(Collectors.toMap(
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
        return id == null ? Optional.empty() : Optional.ofNullable(carsById.get(id));
    }
}
