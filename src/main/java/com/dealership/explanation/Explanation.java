package com.dealership.explanation;

import java.util.List;

/**
 * Plain-language reasons behind a recommendation.
 *
 * @param strengths what the car does well for this user, most points earned first
 * @param drawbacks where the car falls short for this user, most points lost first
 * @param notes     what the match could not measure: when coverage is below 100%, first the demonstrated match,
 *                  potential match, and coverage, then one line per criterion that is not assessed
 */
public record Explanation(List<String> strengths, List<String> drawbacks, List<String> notes) {

    public Explanation {
        strengths = List.copyOf(strengths);
        drawbacks = List.copyOf(drawbacks);
        notes = List.copyOf(notes);
    }
}
