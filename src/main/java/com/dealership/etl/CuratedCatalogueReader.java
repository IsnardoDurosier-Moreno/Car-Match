package com.dealership.etl;

import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reads and checks the curated file. A wrong header rejects the whole file (the columns can't be trusted);
 * a bad row is rejected on its own, with every problem found in it, and the other rows still load.
 * <p>
 * Each row is one configuration. Rows may share a trim (same make, model, year and trim name) when their powertrains
 * differ; a second row with the same trim and the same powertrain is a duplicate, and rows of one trim must agree on
 * its body style. Unknown engine and transmission codes count as equal, as in the database
 * ({@code configurations_powertrain_unique}).
 */
public class CuratedCatalogueReader {

    public static final List<String> COLUMNS = List.of(
            "id", "make", "make_discontinued_year", "model", "year", "trim", "body_style",
            "msrp", "used_market_value", "horsepower", "mpg_city", "mpg_highway",
            "drivetrain", "engine_builder", "engine_code", "engine_cylinders", "transmission", "transmission_code",
            "cargo_capacity_lbs", "towing_capacity_lbs",
            "seating_capacity", "nhtsa_recalls_model", "nhtsa_complaints_model", "sources", "as_of");

    /** A rejected row: its line number in the file, its id if readable, and every problem found. */
    public record RejectedRow(int line, String id, List<String> problems) {}

    public record Result(List<CuratedCar> cars, List<RejectedRow> rejected) {}

    private final LocalDate today;

    public CuratedCatalogueReader(LocalDate today) {
        this.today = today;
    }

    public Result read(Path file) throws IOException {
        return parse(Files.readAllLines(file, StandardCharsets.UTF_8));
    }

    Result parse(List<String> lines) {
        if (lines.isEmpty() || !CsvLine.split(lines.get(0)).equals(COLUMNS)) {
            throw new IllegalArgumentException("Curated file header must be exactly: " + String.join(",", COLUMNS));
        }
        List<CuratedCar> cars = new ArrayList<>();
        List<RejectedRow> rejected = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        Set<String> configurations = new HashSet<>();
        Map<String, BodyStyle> trimBodyStyles = new HashMap<>();

        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.isBlank()) {
                continue;
            }
            int lineNumber = i + 1;
            List<String> values;
            try {
                values = CsvLine.split(line);
            } catch (IllegalArgumentException e) {
                rejected.add(new RejectedRow(lineNumber, null, List.of(e.getMessage())));
                continue;
            }
            if (values.size() != COLUMNS.size()) {
                rejected.add(new RejectedRow(lineNumber, null,
                        List.of("expected " + COLUMNS.size() + " values, found " + values.size())));
                continue;
            }
            Row row = new Row(values);
            CuratedCar car = row.toCar();
            if (car != null) {
                if (!ids.add(car.id())) {
                    row.problems.add("duplicate id " + car.id());
                }
                String trimKey = (car.make() + "|" + car.model() + "|" + car.year() + "|" + car.trim())
                        .toLowerCase(Locale.ROOT);
                String powertrain = car.engineBuilder() + "|" + car.engineCode() + "|" + car.transmission() + "|"
                        + car.transmissionCode() + "|" + car.drivetrain();
                if (!configurations.add(trimKey + "|" + powertrain)) {
                    row.problems.add("duplicate configuration: same make, model, year, trim and powertrain "
                            + "as an earlier row");
                }
                BodyStyle earlier = trimBodyStyles.putIfAbsent(trimKey, car.bodyStyle());
                if (earlier != null && earlier != car.bodyStyle()) {
                    row.problems.add("body_style " + car.bodyStyle() + " differs from " + earlier
                            + " in an earlier row of the same trim");
                }
            }
            if (row.problems.isEmpty()) {
                cars.add(car);
            } else {
                rejected.add(new RejectedRow(lineNumber, row.text("id"), List.copyOf(row.problems)));
            }
        }
        return new Result(List.copyOf(cars), List.copyOf(rejected));
    }

    /** One row's values, and the problems found while converting them. */
    private final class Row {
        private final List<String> values;
        private final List<String> problems = new ArrayList<>();

        Row(List<String> values) {
            this.values = values;
        }

        CuratedCar toCar() {
            String id = required("id");
            if (id != null && !id.matches("[a-z0-9][a-z0-9-]{0,49}")) {
                problems.add("id must be lower-case letters, digits and dashes (max 50): " + id);
            }
            int year = intIn("year", 1990, today.getYear() + 1);
            if (optional("mpg_city") == null ^ optional("mpg_highway") == null) {
                problems.add("mpg_city and mpg_highway go together: give both, or leave both empty (not assessed)");
            }
            if (optional("engine_builder") == null ^ optional("engine_code") == null) {
                problems.add("engine_builder and engine_code go together: give both, or leave both empty "
                        + "(engine not known)");
            }
            CuratedCar car = new CuratedCar(
                    id,
                    required("make"),
                    optionalIntIn("make_discontinued_year", 1886, today.getYear()),
                    required("model"),
                    year,
                    required("trim"),
                    enumValue("body_style", BodyStyle.class),
                    money("msrp"),
                    money("used_market_value"),
                    intIn("horsepower", 1, 2000),
                    optionalIntIn("mpg_city", 1, 200),       // empty = not assessed, never 0
                    optionalIntIn("mpg_highway", 1, 200),
                    enumValue("drivetrain", Drivetrain.class),
                    optional("engine_builder"),
                    optional("engine_code"),
                    intIn("engine_cylinders", 0, 16),       // a cylinder count, not a powertrain indicator
                    enumValue("transmission", Transmission.class),
                    optional("transmission_code"),
                    intIn("cargo_capacity_lbs", 0, 50000),
                    optionalIntIn("towing_capacity_lbs", 0, 50000),
                    intIn("seating_capacity", 1, 20),
                    optional("nhtsa_recalls_model"),
                    optional("nhtsa_complaints_model"),
                    required("sources"),
                    date("as_of"));
            return problems.isEmpty() ? car : null;
        }

        String text(String column) {
            return values.get(COLUMNS.indexOf(column)).trim();
        }

        private String required(String column) {
            String value = text(column);
            if (value.isEmpty()) {
                problems.add(column + " is required");
                return null;
            }
            return value;
        }

        private String optional(String column) {
            String value = text(column);
            return value.isEmpty() ? null : value;
        }

        private int intIn(String column, int min, int max) {
            Integer value = optionalIntIn(column, min, max);
            if (value == null && text(column).isEmpty()) {
                problems.add(column + " is required");
            }
            return value == null ? 0 : value;
        }

        private Integer optionalIntIn(String column, int min, int max) {
            String value = text(column);
            if (value.isEmpty()) {
                return null;
            }
            try {
                int number = Integer.parseInt(value);
                if (number < min || number > max) {
                    problems.add(column + " must be " + min + "-" + max + ", was " + number);
                }
                return number;
            } catch (NumberFormatException e) {
                problems.add(column + " is not a whole number: " + value);
                return null;
            }
        }

        private BigDecimal money(String column) {
            String value = required(column);
            if (value == null) {
                return null;
            }
            try {
                BigDecimal amount = new BigDecimal(value);
                if (amount.signum() <= 0) {
                    problems.add(column + " must be greater than 0, was " + value);
                }
                return amount;
            } catch (NumberFormatException e) {
                problems.add(column + " is not a number: " + value);
                return null;
            }
        }

        private <E extends Enum<E>> E enumValue(String column, Class<E> type) {
            String value = required(column);
            if (value == null) {
                return null;
            }
            try {
                return Enum.valueOf(type, value);
            } catch (IllegalArgumentException e) {
                problems.add(column + " is not one of " + java.util.Arrays.toString(type.getEnumConstants())
                        + ": " + value);
                return null;
            }
        }

        private LocalDate date(String column) {
            String value = required(column);
            if (value == null) {
                return null;
            }
            try {
                LocalDate date = LocalDate.parse(value);
                if (date.isAfter(today)) {
                    problems.add(column + " is in the future: " + value);
                }
                return date;
            } catch (DateTimeParseException e) {
                problems.add(column + " must be a date like 2026-12-27: " + value);
                return null;
            }
        }
    }
}
