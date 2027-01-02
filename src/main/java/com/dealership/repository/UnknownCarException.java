package com.dealership.repository;

/** No catalogue configuration has this public id, so it can't be saved. */
public class UnknownCarException extends RuntimeException {

    public UnknownCarException(String carId) {
        super("No car with id " + carId);
    }
}
