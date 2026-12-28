package com.dealership.explanation;

import java.util.List;

/**
 * Plain-language reasons behind a recommendation.
 *
 * @param strengths what the car does well for this user, most points earned first
 * @param drawbacks where the car falls short for this user, most points lost first
 * @param notes     neutral facts the user should know, e.g. a score that has not been assessed yet
 */
public record Explanation(List<String> strengths, List<String> drawbacks, List<String> notes) {

    public Explanation {
        strengths = List.copyOf(strengths);
        drawbacks = List.copyOf(drawbacks);
        notes = List.copyOf(notes);
    }
}
