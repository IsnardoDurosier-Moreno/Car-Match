package com.dealership.repository;

import com.dealership.model.BodyStyle;
import com.dealership.model.Car;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The seed catalogue, read from {@value #RESOURCE} on the classpath.
 * <p>
 * {@code cars.csv} is the <b>single source</b> of seed data: the in-memory repository reads it here,
 * and the database loads the same file (see {@code db/load_seed.sql}). One row per catalogue entry;
 * the header names the columns. Values must not contain commas or quotes (this reader is deliberately
 * simple and strict: a malformed row fails loudly with its line number rather than being skipped).
 * <p>
 * {@code make_discontinued_year} is empty for active makes; a year means the make is discontinued.
 */
public final class CarSeedData {

    static final String RESOURCE = "db/cars.csv";

    static final List<String> COLUMNS = List.of(
            "id", "make", "make_discontinued_year", "model", "year", "trim", "body_style",
            "msrp", "used_market_value", "horsepower", "mpg_city", "mpg_highway", "reliability_score",
            "drivetrain", "engine_cylinders", "transmission", "aftermarket_support",
            "cargo_capacity_lbs", "seating_capacity");

    private CarSeedData() {
        // static data only
    }

    public static List<Car> createSeedCars() {
        InputStream in = CarSeedData.class.getClassLoader().getResourceAsStream(RESOURCE);
        if (in == null) {
            throw new IllegalStateException("Seed data not found on classpath: " + RESOURCE);
        }
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            return parse(reader.lines().toList());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + RESOURCE, e);
        }
    }

    /** Parses CSV lines (header first). Package-private so tests can feed bad rows. */
    static List<Car> parse(List<String> lines) {
        if (lines.isEmpty() || !Arrays.asList(lines.get(0).split(",", -1)).equals(COLUMNS)) {
            throw new IllegalArgumentException(RESOURCE + ": header must be " + String.join(",", COLUMNS));
        }
        List<Car> cars = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank()) {
                continue;
            }
            int lineNumber = i + 1;
            try {
                cars.add(toCar(line.split(",", -1)));
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(
                        RESOURCE + " line " + lineNumber + ": " + e.getMessage() + " in: " + line, e);
            }
        }
        return cars;
    }

    private static Car toCar(String[] f) {
        if (f.length != COLUMNS.size()) {
            throw new IllegalArgumentException("expected " + COLUMNS.size() + " values, got " + f.length);
        }
        boolean discontinued = !f[2].isBlank();
        if (discontinued) {
            Integer.parseInt(f[2]); // validate the year even though Car only needs the flag
        }
        return new Car(
                f[0],                               // id
                f[1],                               // make
                f[3],                               // model
                f[5],                               // trim
                Integer.parseInt(f[4]),             // year
                BodyStyle.valueOf(f[6]),
                new BigDecimal(f[7]),               // msrp
                new BigDecimal(f[8]),               // used_market_value
                Integer.parseInt(f[9]),             // horsepower
                optionalInt(f[10]),                 // mpg_city: empty = not assessed (never 0)
                optionalInt(f[11]),                 // mpg_highway
                new BigDecimal(f[12]),              // reliability_score
                Drivetrain.valueOf(f[13]),
                Integer.parseInt(f[14]),            // engine_cylinders
                Transmission.valueOf(f[15]),
                new BigDecimal(f[16]),              // aftermarket_support
                discontinued,
                Integer.parseInt(f[17]),            // cargo_capacity_lbs
                Integer.parseInt(f[18]));           // seating_capacity
    }

    private static Integer optionalInt(String value) {
        return value.isBlank() ? null : Integer.parseInt(value);
    }
}
