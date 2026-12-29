package com.dealership.model;

/**
 * A vehicle's powertrain class, as a verified fuel-economy source record classifies it (V5,
 * {@code fuel_economy_records.powertrain}). Never inferred from a model or trim name. A car whose selected record
 * doesn't classify it, or that has no selected record, has no powertrain ({@code null}): unverified, not "other".
 * Diesel, flex-fuel, natural-gas and fuel-cell vehicles stay unclassified for now (owner, 2026-12-28).
 * <p>
 * Fuel efficiency is powertrain-dependent: only GASOLINE and CONVENTIONAL_HYBRID cars are measured in gasoline MPG.
 * BEV and PHEV efficiency is recorded separately and is never compared with gasoline MPG (option A).
 */
public enum Powertrain {
    GASOLINE,
    CONVENTIONAL_HYBRID,
    /** Battery electric. */
    BEV,
    /** Plug-in hybrid. Its gasoline-mode MPG is never treated as its overall efficiency. */
    PHEV;

    /** Whether this powertrain's efficiency is measured in gasoline MPG. */
    public boolean usesGasolineMpg() {
        return this == GASOLINE || this == CONVENTIONAL_HYBRID;
    }
}
