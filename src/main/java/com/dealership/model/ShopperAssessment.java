package com.dealership.model;

import java.util.List;
import java.util.Objects;

/**
 * What a shopper is told about a published reliability or aftermarket assessment (owner, 2026-12-30): the
 * description of the band the reviewer chose and the one-line notes worth mentioning, never the score.
 *
 * @param description the band's description (CURATION.md, rubric version 1)
 * @param notes       the reviewer's shopper notes in a fixed order (areas or categories in rubric order, then
 *                    "worth knowing" notes); empty when there are none, never null
 */
public record ShopperAssessment(String description, List<String> notes) {

    public ShopperAssessment {
        Objects.requireNonNull(description, "description");
        if (description.isBlank()) {
            throw new IllegalArgumentException("a shopper assessment needs its band description");
        }
        notes = List.copyOf(Objects.requireNonNull(notes, "notes"));   // also refuses a null note
    }

    public static ShopperAssessment reliability(int band, List<String> notes) {
        return new ShopperAssessment(ReliabilityBand.of(band).description(), notes);
    }

    public static ShopperAssessment aftermarket(int band, List<String> notes) {
        return new ShopperAssessment(AftermarketBand.of(band).description(), notes);
    }
}
