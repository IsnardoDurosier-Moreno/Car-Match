package com.dealership.model;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * Where a car's published fuel economy comes from: the source file and model-year status of the selected, approved
 * fuel-economy record (V5). Absent for fixture MPG, which has no source.
 *
 * @param sourceKind       FUELECONOMY_GOV_LIVE, FUELECONOMY_GOV_ARCHIVED or EPA_TRENDS
 * @param valueKind        AS_PUBLISHED, or ORIGINAL_STICKER for EPA Trends
 * @param yearStatus       the source's own statement for the model year: FINAL, PRELIMINARY or NOT_STATED. A
 *                         PRELIMINARY value stays PRELIMINARY; it never becomes FINAL in place.
 * @param sourceStatedDate the date the source gives for itself (e.g. "Updated: Friday November 20 2026"), or null
 * @param retrievedAt      when the file was retrieved
 * @param snapshotAt       the archive capture time for an archived file, otherwise null
 */
public record FuelEconomyProvenance(String sourceKind, String valueKind, String yearStatus,
                                    LocalDate sourceStatedDate, OffsetDateTime retrievedAt,
                                    OffsetDateTime snapshotAt) {

    public FuelEconomyProvenance {
        Objects.requireNonNull(sourceKind, "sourceKind");
        Objects.requireNonNull(valueKind, "valueKind");
        Objects.requireNonNull(yearStatus, "yearStatus");
        Objects.requireNonNull(retrievedAt, "retrievedAt");
    }

    public boolean isPreliminary() {
        return "PRELIMINARY".equals(yearStatus);
    }
}
