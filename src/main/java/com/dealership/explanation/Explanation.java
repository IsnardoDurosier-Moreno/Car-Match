package com.dealership.explanation;

import java.util.List;

/**
 * Plain-language reasons behind a recommendation.
 *
 * @param strengths what the car does well for this user, most points earned first
 * @param drawbacks where the car falls short for this user, most points lost first
 */
public record Explanation(List<String> strengths, List<String> drawbacks) {

    public Explanation {
        strengths = List.copyOf(strengths);
        drawbacks = List.copyOf(drawbacks);
    }
}
