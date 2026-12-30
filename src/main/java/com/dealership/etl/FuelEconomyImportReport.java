package com.dealership.etl;

import com.dealership.etl.FuelEconomyGovVehicles.Vehicle;
import com.dealership.etl.FuelEconomySourceManifest.Source;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The plain-text report of one fuel-economy import: what was loaded, per model year and powertrain class; what stayed
 * unclassified and why (grouped by the source fields that decided it); mild hybrids; where drivetrain, transmission
 * or cylinders stayed NULL and what the source said instead; which value fields were not given.
 */
final class FuelEconomyImportReport {

    private FuelEconomyImportReport() {
    }

    static String toText(Source source, String database, FuelEconomyImporter.Result r) {
        StringBuilder out = new StringBuilder();
        out.append("Fuel-economy import into ").append(database).append('\n');
        out.append("  source ").append(source.key()).append(" (id ").append(r.sourceId()).append(", ")
                .append(r.newSource() ? "new" : "already recorded").append("), SHA-256 ")
                .append(source.sha256(), 0, 12).append("..., ").append(source.approvedUse()).append('\n');
        line(out, "model years loaded", r.yearsLoaded().isEmpty() ? "none" : r.yearsLoaded().toString());
        if (!r.yearsAlreadyLoaded().isEmpty()) {
            line(out, "already loaded (skipped)", r.yearsAlreadyLoaded().toString());
        }
        if (!r.yearsWithoutRows().isEmpty()) {
            line(out, "not in the file (skipped)", r.yearsWithoutRows().toString());
        }
        for (int year : r.yearsLoaded()) {
            line(out, "MY" + year + " status", source.statusOf(year).status());
        }
        List<Vehicle> v = r.loaded();
        line(out, "records", String.valueOf(v.size()));
        line(out, "values", String.valueOf(r.valuesWritten()));
        if (v.isEmpty()) {
            line(out, "differences between approved mappings", String.valueOf(r.approvedDifferences()));
            return out.toString();
        }

        out.append("  records per model year and class:\n");
        Map<Integer, Map<String, Long>> perYear = new TreeMap<>();
        for (Vehicle x : v) {
            perYear.computeIfAbsent(x.modelYear(), y -> new TreeMap<>())
                    .merge(x.powertrain() == null ? "unclassified" : x.powertrain(), 1L, Long::sum);
        }
        perYear.forEach((year, classes) -> out.append("    MY").append(year).append(": ").append(classes)
                .append('\n'));

        group(out, "unclassified (no values; raw row kept), by atvType | fuelType1 | fuelType2",
                v.stream().filter(x -> x.powertrain() == null).toList(),
                x -> x.raw().get("atvType") + " | " + x.raw().get("fuelType1") + " | " + x.raw().get("fuelType2"));
        line(out, "mild hybrids (classed CONVENTIONAL_HYBRID, as EPA's atvType)",
                String.valueOf(v.stream().filter(Vehicle::mildHybrid).count()));
        group(out, "drivetrain NULL (a mapping needs a written resolution), by source text",
                v.stream().filter(x -> x.drivetrain() == null).toList(), x -> "'" + x.raw().get("drive") + "'");
        group(out, "transmission NULL (a mapping needs a written resolution), by source text",
                v.stream().filter(x -> x.transmission() == null).toList(), x -> "'" + x.raw().get("trany") + "'");
        group(out, "cylinders NULL, by class", v.stream().filter(x -> x.cylinders() == null).toList(),
                x -> x.powertrain() == null ? "unclassified" : x.powertrain());
        group(out, "value fields not given (0 or blank; no row), by field",
                v.stream().flatMap(x -> x.notGiven().stream().map(f -> new Object[] {x, f})).toList(),
                pair -> (String) pair[1]);
        line(out, "differences between approved mappings", String.valueOf(r.approvedDifferences()));
        return out.toString();
    }

    private static void line(StringBuilder out, String label, String value) {
        out.append("  ").append(label).append(": ").append(value).append('\n');
    }

    private static <T> void group(StringBuilder out, String label, List<T> items, Function<T, String> key) {
        out.append("  ").append(label).append(": ").append(items.size()).append('\n');
        items.stream().collect(Collectors.groupingBy(key, Collectors.counting())).entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder())
                        .thenComparing(Map.Entry.comparingByKey()))
                .forEach(e -> out.append("    ").append(String.format("%6d", e.getValue())).append("  ")
                        .append(e.getKey()).append('\n'));
    }
}
