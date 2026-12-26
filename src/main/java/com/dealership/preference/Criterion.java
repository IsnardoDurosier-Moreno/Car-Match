package com.dealership.preference;

/**
 * The things a car is scored on. A user can rate how important each one is (0-10);
 * RecommendationScorer produces one sub-score (0-100) per criterion.
 * Declaration order is the order criteria are summed and reported.
 */
public enum Criterion {
    BUDGET,
    FUEL_ECONOMY,
    PERFORMANCE,
    DRIVETRAIN_TRANSMISSION,
    USE_CASE,
    RELIABILITY,
    AFTERMARKET
}
