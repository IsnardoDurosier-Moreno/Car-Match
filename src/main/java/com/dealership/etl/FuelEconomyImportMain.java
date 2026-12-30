package com.dealership.etl;

import com.dealership.config.DatabaseConfig;
import com.dealership.etl.FuelEconomyMappingResearch.Candidate;
import com.dealership.etl.FuelEconomyMappingResearch.Candidates;
import com.dealership.etl.FuelEconomyMappingResearch.Configuration;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Imports saved fuel-economy source files and helps research mappings. Run on demand, never during a user request.
 * The database is the demo catalogue, car_dealership_demo, unless DB_URL names another (see DatabaseConfig): V5
 * allows development-only sources only in DEMO and TEST catalogues, and the real catalogue is refused.
 * <pre>
 * mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.FuelEconomyImportMain \
 *     -Dexec.args="import fueleconomy-gov-vehicles-2026-11-29 [--years 2023,2024]"
 * mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.FuelEconomyImportMain \
 *     -Dexec.args="candidates c001 [--search 'civic'] [--all] [--limit 50]"
 * mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.FuelEconomyImportMain \
 *     -Dexec.args="propose c001 1234 RESEARCHER 'name' --trim-coverage '...' --engine '...'
 *                  [--drivetrain-resolution '...'] [--transmission-resolution '...']"
 * </pre>
 * {@code import} reads the file named in {@code data/sources/fuel-economy-sources.json} (or {@code --manifest}),
 * after checking its size and SHA-256. Without {@code --years} it loads every model year in the target catalogue.
 * Approval stays with the OWNER in SQL ({@code decide_fuel_economy_mapping}; see README).
 * Exit codes: 0 done, 1 refused, 2 usage.
 */
public final class FuelEconomyImportMain {

    private static final String USAGE = String.join("\n",
            "Usage: FuelEconomyImportMain import <source key> [--years Y,Y] [--manifest file]",
            "   or: FuelEconomyImportMain candidates <public id> [--search text] [--all] [--limit N]",
            "   or: FuelEconomyImportMain propose <public id> <record id> OWNER|RESEARCHER <name>",
            "           --trim-coverage <note> --engine <note>",
            "           [--drivetrain-resolution <note>] [--transmission-resolution <note>]");

    private static final Set<String> VALUE_OPTIONS = Set.of("--years", "--manifest", "--search", "--limit",
            "--trim-coverage", "--engine", "--drivetrain-resolution", "--transmission-resolution");
    private static final Set<String> FLAGS = Set.of("--all");

    private FuelEconomyImportMain() {
    }

    /** Positional words and options, as given. */
    record Arguments(List<String> words, Map<String, String> options) {

        static Arguments parse(String[] args) {
            List<String> words = new ArrayList<>();
            Map<String, String> options = new HashMap<>();
            for (int i = 0; i < args.length; i++) {
                String a = args[i];
                if (FLAGS.contains(a)) {
                    options.put(a, "true");
                } else if (VALUE_OPTIONS.contains(a)) {
                    if (i + 1 >= args.length || options.put(a, args[++i]) != null) {
                        throw new IllegalArgumentException(a + " needs one value");
                    }
                } else if (a.startsWith("--")) {
                    throw new IllegalArgumentException("unknown option " + a);
                } else {
                    words.add(a);
                }
            }
            return new Arguments(words, options);
        }

        boolean valid() {
            if (words.isEmpty()) {
                return false;
            }
            Set<String> allowed = switch (words.get(0)) {
                case "import" -> Set.of("--years", "--manifest");
                case "candidates" -> Set.of("--search", "--all", "--limit");
                case "propose" -> Set.of("--trim-coverage", "--engine", "--drivetrain-resolution",
                        "--transmission-resolution");
                default -> Set.of();
            };
            int expectedWords = switch (words.get(0)) {
                case "import", "candidates" -> 2;
                case "propose" -> 5;
                default -> -1;
            };
            boolean required = !words.get(0).equals("propose")
                    || (options.containsKey("--trim-coverage") && options.containsKey("--engine"));
            return words.size() == expectedWords && allowed.containsAll(options.keySet()) && required;
        }
    }

    public static void main(String[] args) {
        Arguments a;
        try {
            a = Arguments.parse(args);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage() + "\n" + USAGE);
            System.exit(2);
            return;
        }
        if (!a.valid()) {
            System.err.println(USAGE);
            System.exit(2);
        }
        int exit = 0;
        DatabaseConfig database = null;
        try {
            Set<Integer> years = years(a.options().get("--years"));
            int limit = Integer.parseInt(a.options().getOrDefault("--limit", "50"));
            if (a.words().get(0).equals("propose")) {
                Integer.parseInt(a.words().get(2));
            }
            database = DatabaseConfig.demo();       // checks the schema is up to date first
            String name = DatabaseConfig.fromEnvironment(DatabaseConfig.DEMO_DATABASE).database();
            switch (a.words().get(0)) {
                case "import" -> {
                    Path manifest = Path.of(a.options().getOrDefault("--manifest",
                            FuelEconomySourceManifest.DEFAULT_PATH.toString()));
                    FuelEconomySourceManifest.Source source = FuelEconomySourceManifest.read(manifest)
                            .source(a.words().get(1));
                    List<FuelEconomyGovVehicles.Vehicle> vehicles =
                            FuelEconomyGovVehicles.parse(FuelEconomySourceFile.readVerified(source, source.file()));
                    FuelEconomyImporter.Result result =
                            new FuelEconomyImporter(database.getDataSource()).load(source, vehicles, years);
                    System.out.print(FuelEconomyImportReport.toText(source, name, result));
                }
                case "candidates" -> System.out.print(candidatesText(new FuelEconomyMappingResearch(
                        database.getDataSource()).candidates(a.words().get(1), a.options().get("--search"),
                        a.options().containsKey("--all"), limit)));
                default -> {
                    int id = new FuelEconomyMappingResearch(database.getDataSource()).propose(a.words().get(1),
                            Integer.parseInt(a.words().get(2)), a.words().get(3), a.words().get(4),
                            a.options().get("--trim-coverage"), a.options().get("--engine"),
                            a.options().get("--drivetrain-resolution"), a.options().get("--transmission-resolution"));
                    System.out.println("Proposed mapping " + id + ": " + a.words().get(1) + " -> record "
                            + a.words().get(2) + " (PROPOSED; only the OWNER can approve it)");
                }
            }
        } catch (NumberFormatException e) {
            System.err.println("Not a number: " + e.getMessage() + "\n" + USAGE);
            exit = 2;
        } catch (IllegalStateException | java.io.UncheckedIOException e) {
            System.err.println("Refused: " + e.getMessage());
            exit = 1;
        } finally {
            if (database != null) {
                database.close();
            }
        }
        System.exit(exit);
    }

    /** "2023,2024" as a set; null or blank = none named (every year in the catalogue). */
    static Set<Integer> years(String text) {
        Set<Integer> years = new TreeSet<>();
        if (text == null || text.isBlank()) {
            return years;
        }
        for (String y : text.split(",")) {
            years.add(Integer.parseInt(y.strip()));
        }
        return years;
    }

    static String candidatesText(Candidates result) {
        Configuration c = result.configuration();
        StringBuilder out = new StringBuilder();
        out.append(String.format("%s: MY%d %s %s %s | %s %s%s | %s cyl | claim %s%n", c.publicId(), c.modelYear(),
                c.make(), c.model(), c.trim(), c.drivetrain(), c.transmission(),
                c.transmissionCode() == null ? "" : " (" + c.transmissionCode() + ")",
                c.cylinders() == null ? "?" : c.cylinders(),
                c.powertrainClaim() == null ? "none (approval needs one)" : c.powertrainClaim()));
        out.append(String.format("%d candidate(s)%s; showing %d. Names are a search aid only: the facts decide.%n",
                result.matched(), result.hiddenConflicts() > 0
                        ? ", " + result.hiddenConflicts() + " more with conflicting facts (--all shows them)" : "",
                result.shown().size()));
        for (Candidate x : result.shown()) {
            out.append(String.format("  record %d  [%s, source %d %s, MY %s]  %s %s%n", x.recordId(), x.externalId(),
                    x.sourceId(), x.sourceKind(), x.yearStatus(), x.make(), x.model()));
            out.append(String.format("      %s | %s | %s ('%s'%s) | %s cyl, %s L | %s | combined %s%s%n",
                    x.powertrain() == null ? "unclassified" : x.powertrain(), orNull(x.drivetrain()),
                    orNull(x.transmission()), x.trany(), x.gears() == null ? "" : ", " + x.gears() + " gears",
                    x.cylinders() == null ? "?" : x.cylinders(), orNull(x.displacement()), x.engineText(),
                    orNull(x.combined()), x.suspended() ? " | SUSPENDED" : ""));
            if (!x.conflicts().isEmpty()) {
                out.append("      conflicts: ").append(String.join("; ", x.conflicts())).append('\n');
            }
            if (!x.resolutions().isEmpty()) {
                out.append("      needs a written resolution: ").append(String.join(", ", x.resolutions()))
                        .append('\n');
            }
        }
        return out.toString();
    }

    private static String orNull(String s) {
        return s == null || s.isEmpty() ? "NULL" : s;
    }
}
