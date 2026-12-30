package com.dealership.etl;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Made-up vehicles.csv rows in the real file's 84-column layout, for the importer's tests. Nothing here is EPA data
 * (redistribution is not licensed): makes, models, ids and figures are invented. A row starts as a plain gasoline car
 * of model year 2024 with the facts of the demo Civic (c001: FWD, CVT, 4 cylinders) and is changed with {@link #with}.
 */
final class VehiclesCsvFixture {

    static final String MAKE = "Example Motors";

    /** The header in a fixed order (the real file's order is not required, only its set of columns). */
    static final List<String> HEADER = FuelEconomyGovVehicles.COLUMNS.stream().sorted().toList();

    private VehiclesCsvFixture() {
    }

    /** A row builder; every column starts blank. */
    static final class Row {
        final Map<String, String> cells = new LinkedHashMap<>();

        Row with(String column, String value) {
            if (!FuelEconomyGovVehicles.COLUMNS.contains(column)) {
                throw new IllegalArgumentException("not a vehicles.csv column: " + column);
            }
            cells.put(column, value);
            return this;
        }
    }

    /** A gasoline car: 31/40/35 MPG, FWD, 'Automatic (AV-S7)', 4 cylinders. */
    static Row gasoline(String id, int year) {
        Row r = new Row();
        HEADER.forEach(c -> r.cells.put(c, ""));
        return r.with("id", id).with("year", String.valueOf(year)).with("make", MAKE).with("model", "Sedan " + id)
                .with("baseModel", "Sedan").with("atvType", "").with("fuelType1", "Regular Gasoline")
                .with("fuelType2", "").with("fuelType", "Regular").with("eng_dscr", "")
                .with("drive", "Front-Wheel Drive").with("trany", "Automatic (AV-S7)").with("cylinders", "4")
                .with("displ", "2.0").with("city08", "31").with("highway08", "40").with("comb08", "35")
                .with("mfrCode", "EXM").with("engId", id).with("createdOn", "Tue Jan 01 00:00:00 EST 2013")
                .with("modifiedOn", "Mon Sep 15 10:20:30 EDT 2025");
    }

    static Row hybrid(String id, int year) {
        return gasoline(id, year).with("atvType", "Hybrid").with("eng_dscr", "Hybrid")
                .with("city08", "50").with("highway08", "48").with("comb08", "49");
    }

    /** A BEV: 120/100/110 MPGe, 28.5/33.7/30.9 kWh/100 mi, range 300; also city/highway range, never stored. */
    static Row bev(String id, int year) {
        return gasoline(id, year).with("atvType", "EV").with("fuelType1", "Electricity").with("fuelType", "Electricity")
                .with("cylinders", "").with("displ", "").with("trany", "Automatic (A1)")
                .with("city08", "120").with("highway08", "100").with("comb08", "110")
                .with("cityE", "28.5000").with("highwayE", "33.7").with("combE", "30.9")
                .with("range", "300").with("rangeCity", "310.5").with("rangeHwy", "289.2");
    }

    /**
     * A PHEV: gasoline mode 40/38/39 MPG, electric 100/90/95 MPGe, composite 70/65/68 MPGe, electric range 35; also
     * the undefined range, cityE and rangeCityA, never stored.
     */
    static Row phev(String id, int year) {
        return gasoline(id, year).with("atvType", "Plug-in Hybrid").with("fuelType2", "Electricity")
                .with("fuelType", "Regular Gas and Electricity").with("eng_dscr", "PHEV")
                .with("city08", "40").with("highway08", "38").with("comb08", "39")
                .with("cityA08", "100").with("highwayA08", "90").with("combA08", "95")
                .with("phevCity", "70").with("phevHwy", "65").with("phevComb", "68")
                .with("rangeA", "35").with("range", "450").with("cityE", "30.0").with("highwayE", "34.0")
                .with("combE", "32.0").with("rangeCityA", "36.12").with("rangeHwyA", "33.9");
    }

    /** The file's lines: header, then one line per row (values with commas are quoted, as in the real file). */
    static List<String> lines(Row... rows) {
        List<String> lines = new ArrayList<>();
        lines.add(String.join(",", HEADER));
        for (Row r : rows) {
            lines.add(String.join(",", HEADER.stream().map(c -> quote(r.cells.get(c))).toList()));
        }
        return lines;
    }

    private static String quote(String value) {
        return value.contains(",") ? "\"" + value + "\"" : value;
    }

    /**
     * The zip entry's fixed modification time. Without it, Java stamps the current time (2-second resolution) into
     * the zip, so the same lines written twice could give different bytes, a different SHA-256, and a "new" source.
     */
    static final LocalDateTime ENTRY_TIME = LocalDateTime.of(2026, 11, 29, 15, 58, 2);

    /**
     * Writes the lines as vehicles.csv (CRLF, like the real file) inside {@code dir/vehicles.csv.zip}. The same lines
     * always give the same bytes, as re-reading the same file on disk does.
     */
    static Path zip(Path dir, List<String> lines) throws IOException {
        Path zip = dir.resolve("vehicles.csv.zip");
        try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream z = new ZipOutputStream(out)) {
            ZipEntry entry = new ZipEntry("vehicles.csv");
            entry.setTimeLocal(ENTRY_TIME);
            z.putNextEntry(entry);
            z.write(csvBytes(lines));
            z.closeEntry();
        }
        return zip;
    }

    static byte[] csvBytes(List<String> lines) {
        return (String.join("\r\n", lines) + "\r\n").getBytes(StandardCharsets.UTF_8);
    }

    /** A manifest entry describing exactly this zip (made-up URLs), with MY2027 PRELIMINARY and the rest NOT_STATED. */
    static FuelEconomySourceManifest.Source source(Path zip, List<String> lines) throws IOException {
        byte[] zipBytes = Files.readAllBytes(zip);
        byte[] csv = csvBytes(lines);
        return new FuelEconomySourceManifest.Source("test-vehicles", FuelEconomySourceManifest.VEHICLES_CSV,
                "FUELECONOMY_GOV_ARCHIVED", "https://example.org/vehicles.csv.zip",
                "https://example.org/archive/vehicles.csv.zip", Instant.parse("2026-11-29T15:58:02Z"), zip,
                FuelEconomySourceFile.sha256(zipBytes), zipBytes.length, "vehicles.csv",
                FuelEconomySourceFile.sha256(csv), csv.length, Instant.parse("2026-12-30T07:33:52Z"),
                LocalDate.of(2026, 11, 20), "DEVELOPMENT_ONLY", "test limitations", "test notes",
                Instant.parse("2026-12-28T21:10:00Z"),
                new FuelEconomySourceManifest.YearStatus("NOT_STATED", "test: no status stated"),
                Map.of(2027, new FuelEconomySourceManifest.YearStatus("PRELIMINARY", "test: stated preliminary")));
    }
}
