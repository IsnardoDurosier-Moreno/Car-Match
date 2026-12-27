package com.dealership.api;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Translates {@code UserPreferences} field names into the names the API's request uses, so an error points at
 * the field the client actually sent. Must match {@code RecommendationController.toUserPreferences}; names
 * that are the same in both (budgetMax, minPassengers, ...) need no entry.
 */
final class ApiFieldNames {

    private static final Map<String, String> CORE_TO_API = Map.of(
            "preferredBudgetMin", "budgetMin",
            "requiredMinHorsepower", "minHorsepower",
            "requiredMaxHorsepower", "maxHorsepower",
            "requiredMinMpg", "minMpg");

    // Whole words only, so "requiredMinMpg" is never matched inside a longer name.
    private static final Pattern NAMES = Pattern.compile("\\b(" + String.join("|", CORE_TO_API.keySet()) + ")\\b");

    private ApiFieldNames() {
    }

    /** The field name, or the API's name for it. */
    static String field(String coreName) {
        return CORE_TO_API.getOrDefault(coreName, coreName);
    }

    /** The text with every core field name in it replaced, e.g. inside "must be at most requiredMaxHorsepower (200)". */
    static String text(String coreText) {
        Matcher m = NAMES.matcher(coreText);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            m.appendReplacement(out, Matcher.quoteReplacement(CORE_TO_API.get(m.group(1))));
        }
        m.appendTail(out);
        return out.toString();
    }
}
