package com.dealership.model;

/** Where a car's MPG comes from, so fixture figures are never presented as verified. */
public enum MpgSource {
    /** Copied from a selected, OWNER-approved fuel-economy record (see {@link FuelEconomyProvenance}). */
    SOURCE_RECORD,
    /** Made-up demo or test data (DEMO and TEST catalogues, and the in-memory fixtures): not verified. */
    FIXTURE
}
