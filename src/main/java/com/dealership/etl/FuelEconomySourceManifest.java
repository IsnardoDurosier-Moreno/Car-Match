package com.dealership.etl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The committed provenance record of every fuel-economy file the importer accepts
 * ({@code data/sources/fuel-economy-sources.json}). Provenance lives here, reviewed in git, so nothing about a source
 * is typed on the command line. Each entry names the file, its expected size and SHA-256 (and those of the CSV inside
 * the zip), its URLs and snapshot time, the source's own date, and each model year's status as the source states it,
 * with the evidence. A year without its own entry gets the {@code default} status, which for vehicles.csv is
 * NOT_STATED: a status is never inferred.
 */
public final class FuelEconomySourceManifest {

    public static final Path DEFAULT_PATH = Path.of("data/sources/fuel-economy-sources.json");

    /** The only file format PR B reads. EPA Trends is deferred (owner, 2026-12-30). */
    static final String VEHICLES_CSV = "FUELECONOMY_GOV_VEHICLES_CSV";

    private static final Set<String> SOURCE_KINDS =
            Set.of("FUELECONOMY_GOV_LIVE", "FUELECONOMY_GOV_ARCHIVED", "EPA_TRENDS");
    private static final Set<String> YEAR_STATUSES = Set.of("FINAL", "PRELIMINARY", "NOT_STATED");

    private final Map<String, Source> sources;

    private FuelEconomySourceManifest(Map<String, Source> sources) {
        this.sources = sources;
    }

    /** One model year's status as the source states it, and where that was read. */
    public record YearStatus(String status, String evidence) {
    }

    /** One manifest entry. Every field is required except {@code archivedUrl} and {@code snapshotAt} (live sources). */
    public record Source(String key, String format, String sourceKind, String originalUrl, String archivedUrl,
                         Instant snapshotAt, Path file, String sha256, long sizeBytes, String entry,
                         String entrySha256, long entrySizeBytes, Instant retrievedAt, LocalDate sourceStatedDate,
                         String approvedUse, String limitations, String notes, Instant yearStatusCheckedAt,
                         YearStatus defaultYearStatus, Map<Integer, YearStatus> yearStatuses) {

        /** The status for {@code modelYear}: its own entry, otherwise the default. */
        public YearStatus statusOf(int modelYear) {
            return yearStatuses.getOrDefault(modelYear, defaultYearStatus);
        }
    }

    public static FuelEconomySourceManifest read(Path path) {
        try {
            return parse(new ObjectMapper().readTree(path.toFile()));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the fuel-economy source manifest " + path, e);
        }
    }

    /** @throws IllegalStateException listing every missing or invalid field */
    static FuelEconomySourceManifest parse(JsonNode root) {
        List<String> problems = new ArrayList<>();
        Map<String, Source> sources = new LinkedHashMap<>();
        JsonNode list = root.path("sources");
        if (!list.isArray() || list.isEmpty()) {
            throw new IllegalStateException("The fuel-economy source manifest lists no sources");
        }
        for (JsonNode node : list) {
            Fields f = new Fields(node, problems);
            String key = f.text("key");
            String kind = f.text("sourceKind");
            if (kind != null && !SOURCE_KINDS.contains(kind)) {
                problems.add(key + ": unknown sourceKind " + kind);
            }
            boolean archived = "FUELECONOMY_GOV_ARCHIVED".equals(kind);
            String sha = f.text("sha256");
            String entrySha = f.text("entrySha256");
            for (String s : new String[] {sha, entrySha}) {
                if (s != null && !s.matches("[0-9a-f]{64}")) {
                    problems.add(key + ": not a lower-case SHA-256: " + s);
                }
            }
            JsonNode years = node.path("yearStatus");
            Instant checkedAt = new Fields(years, problems, key + ".yearStatus").instant("checkedAt");
            YearStatus defaultStatus = yearStatus(years.path("default"), key + ".yearStatus.default", problems);
            Map<Integer, YearStatus> statuses = new LinkedHashMap<>();
            years.path("years").fields().forEachRemaining(e -> {
                try {
                    statuses.put(Integer.parseInt(e.getKey()),
                            yearStatus(e.getValue(), key + ".yearStatus." + e.getKey(), problems));
                } catch (NumberFormatException ex) {
                    problems.add(key + ": not a model year: " + e.getKey());
                }
            });
            Source source = new Source(key, f.text("format"), kind, f.text("originalUrl"),
                    archived ? f.text("archivedUrl") : f.optionalText("archivedUrl"),
                    archived ? f.instant("snapshotAt") : f.optionalInstant("snapshotAt"),
                    f.text("file") == null ? null : Path.of(f.text("file")), sha, f.positive("sizeBytes"),
                    f.text("entry"), entrySha, f.positive("entrySizeBytes"), f.instant("retrievedAt"),
                    f.date("sourceStatedDate"), f.text("approvedUse"), f.text("limitations"), f.text("notes"),
                    checkedAt, defaultStatus, Map.copyOf(statuses));
            if (source.format() != null && !VEHICLES_CSV.equals(source.format())) {
                problems.add(key + ": unsupported format " + source.format() + " (only " + VEHICLES_CSV + ")");
            }
            if (source.approvedUse() != null && !"DEVELOPMENT_ONLY".equals(source.approvedUse())) {
                problems.add(key + ": approvedUse must be DEVELOPMENT_ONLY until licensing is resolved");
            }
            if (key != null && sources.put(key, source) != null) {
                problems.add("duplicate key " + key);
            }
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException("The fuel-economy source manifest is invalid: " + problems);
        }
        return new FuelEconomySourceManifest(Map.copyOf(sources));
    }

    private static YearStatus yearStatus(JsonNode node, String where, List<String> problems) {
        Fields f = new Fields(node, problems, where);
        String status = f.text("status");
        if (status != null && !YEAR_STATUSES.contains(status)) {
            problems.add(where + ": unknown status " + status);
        }
        return new YearStatus(status, f.text("evidence"));
    }

    /** @throws IllegalStateException if the manifest has no such key */
    public Source source(String key) {
        Source source = sources.get(key);
        if (source == null) {
            throw new IllegalStateException("No source '" + key + "' in the manifest; known: " + sources.keySet());
        }
        return source;
    }

    /** Reads required and optional fields of one JSON object, collecting problems instead of failing on the first. */
    private static final class Fields {
        private final JsonNode node;
        private final List<String> problems;
        private final String where;

        Fields(JsonNode node, List<String> problems) {
            this(node, problems, node.path("key").asText("(no key)"));
        }

        Fields(JsonNode node, List<String> problems, String where) {
            this.node = node;
            this.problems = problems;
            this.where = where;
        }

        String text(String name) {
            String value = optionalText(name);
            if (value == null) {
                problems.add(where + ": missing " + name);
            }
            return value;
        }

        String optionalText(String name) {
            JsonNode v = node.path(name);
            return v.isTextual() && !v.asText().isBlank() ? v.asText() : null;
        }

        long positive(String name) {
            JsonNode v = node.path(name);
            if (!v.canConvertToLong() || v.asLong() <= 0) {
                problems.add(where + ": " + name + " must be a positive whole number");
                return 0;
            }
            return v.asLong();
        }

        Instant instant(String name) {
            String value = text(name);
            return value == null ? null : parseInstant(name, value);
        }

        Instant optionalInstant(String name) {
            String value = optionalText(name);
            return value == null ? null : parseInstant(name, value);
        }

        private Instant parseInstant(String name, String value) {
            try {
                return Instant.parse(value);
            } catch (DateTimeParseException e) {
                problems.add(where + ": " + name + " is not an ISO-8601 UTC time: " + value);
                return null;
            }
        }

        LocalDate date(String name) {
            String value = text(name);
            try {
                return value == null ? null : LocalDate.parse(value);
            } catch (DateTimeParseException e) {
                problems.add(where + ": " + name + " is not a date: " + value);
                return null;
            }
        }
    }
}
