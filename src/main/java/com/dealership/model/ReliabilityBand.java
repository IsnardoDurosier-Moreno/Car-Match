package com.dealership.model;

/**
 * The reliability bands of rubric version 1 (CURATION.md, approved by the owner on 2026-12-30). The database stores
 * the band the reviewer chose by its lowest score ({@code assessments.band}); shoppers see only the description,
 * never the score or the band's range.
 */
public enum ReliabilityBand {
    BAND_90(90, "no recurring serious problems in strong evidence; expected costs are routine maintenance"),
    BAND_75(75, "minor recurring issues with well-understood, inexpensive fixes"),
    BAND_60(60, "some recurring moderate issues, or one serious issue limited to specific years or parts"),
    BAND_40(40, "recurring moderate-to-serious issues across the configuration"),
    BAND_20(20, "widely reported major failures (engine, transmission, electrical) with expensive repairs"),
    BAND_1(1, "systemic, expensive, or safety-relevant failures across the configuration");

    private final int lowestScore;
    private final String description;

    ReliabilityBand(int lowestScore, String description) {
        this.lowestScore = lowestScore;
        this.description = description;
    }

    public int lowestScore() {
        return lowestScore;
    }

    public String description() {
        return description;
    }

    /** @throws IllegalArgumentException if no band starts at {@code lowestScore} */
    public static ReliabilityBand of(int lowestScore) {
        for (ReliabilityBand band : values()) {
            if (band.lowestScore == lowestScore) {
                return band;
            }
        }
        throw new IllegalArgumentException("no reliability band starts at " + lowestScore);
    }
}
