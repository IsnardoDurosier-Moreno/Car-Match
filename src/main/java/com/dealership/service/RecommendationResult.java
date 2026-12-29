package com.dealership.service;

import com.dealership.model.CarRecommendation;
import com.dealership.model.Exclusion;

import java.util.List;

/**
 * The ranked recommendations, plus the cars left out with a stated reason (today: a minimum MPG that the car's MPG
 * can't be verified against). Cars removed by dealership policy, or whose known values fail a requirement, are not
 * listed as exclusions.
 */
public record RecommendationResult(List<CarRecommendation> recommendations, List<Exclusion> exclusions) {

    public RecommendationResult {
        recommendations = List.copyOf(recommendations);
        exclusions = List.copyOf(exclusions);
    }
}
