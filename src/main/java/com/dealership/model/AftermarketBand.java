package com.dealership.model;

/**
 * The aftermarket-support bands of rubric version 1 (CURATION.md, approved by the owner on 2026-12-30). As
 * {@link ReliabilityBand}: stored by the band's lowest score; shoppers see only the description.
 */
public enum AftermarketBand {
    BAND_90(90, "huge choice of performance, cosmetic, and functional parts from many manufacturers; large, active "
            + "community; extensive documentation and tuning support"),
    BAND_75(75, "broad choice in most categories; active community; good documentation"),
    BAND_60(60, "solid choice in some categories; parts and help findable with effort"),
    BAND_40(40, "limited choice, mostly maintenance and replacement parts; small community"),
    BAND_20(20, "few aftermarket parts; replacement parts sometimes hard to find"),
    BAND_1(1, "virtually no aftermarket; even replacement parts are scarce");

    private final int lowestScore;
    private final String description;

    AftermarketBand(int lowestScore, String description) {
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
    public static AftermarketBand of(int lowestScore) {
        for (AftermarketBand band : values()) {
            if (band.lowestScore == lowestScore) {
                return band;
            }
        }
        throw new IllegalArgumentException("no aftermarket band starts at " + lowestScore);
    }
}
