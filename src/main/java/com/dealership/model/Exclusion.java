package com.dealership.model;

/**
 * A car left out of the results for a stated reason, reported to the user rather than silently dropped. Today the
 * only reason is a minimum-MPG requirement that the car's MPG can't be verified against (owner, 2026-12-28): unknown
 * MPG never passes, and is never treated as 0 or estimated.
 *
 * @param requirement the request field the user set, e.g. "requiredMinMpg"
 * @param reason      a stable code, e.g. {@link #FUEL_ECONOMY_NOT_VERIFIED}
 * @param message     the explanation shown to the user
 */
public record Exclusion(String carId, String make, String model, int year, String trim,
                        String requirement, String reason, String message) {

    public static final String FUEL_ECONOMY_NOT_VERIFIED = "FUEL_ECONOMY_NOT_VERIFIED";

    /** A car excluded because the user requires at least {@code requiredMinMpg} and its MPG is unavailable. */
    public static Exclusion unverifiedMpg(Car car, int requiredMinMpg) {
        return new Exclusion(car.getId(), car.getMake(), car.getModel(), car.getYear(), car.getTrim(),
                "requiredMinMpg", FUEL_ECONOMY_NOT_VERIFIED,
                "Excluded: You require at least " + requiredMinMpg
                        + " MPG, but this vehicle's verified gasoline MPG is unavailable.");
    }
}
