package com.dealership.policy;

import java.util.Set;

/**
 * Dealership-wide business rules. Unlike UserPreferences, these apply to every user
 * and cannot be turned off by anyone using the site.
 */
public final class DealershipPolicy {

    /** Makes the dealership never offers. Compared case-insensitively. */
    public static final Set<String> EXCLUDED_MAKES = Set.of("Tesla");

    /** Customer-facing wording for the exclusion, shared by the API and the website. */
    public static final String EXCLUDED_MAKES_MESSAGE =
            "Yes, all cars, except Teslas. We don't deal with that over here.";

    private DealershipPolicy() {
        // constants only; not meant to be instantiated
    }
}
