package com.dealership.repository;

import java.time.Instant;

/** A car a user saved: the car's public id (e.g. "c001", a catalogue configuration) and when it was saved. */
public record SavedVehicle(String carId, Instant savedAt) {
}
