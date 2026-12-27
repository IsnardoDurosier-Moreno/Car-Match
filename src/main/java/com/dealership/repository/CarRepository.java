package com.dealership.repository;

import com.dealership.model.Car;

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
}
