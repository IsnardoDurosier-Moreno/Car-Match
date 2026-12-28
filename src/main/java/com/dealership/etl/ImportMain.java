package com.dealership.etl;

import com.dealership.config.DatabaseConfig;
import com.dealership.config.DatabaseMigrations;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

/**
 * Imports the curated catalogue and NHTSA counts into PostgreSQL. Run on demand, never during a user request:
 * <pre>
 * mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.ImportMain -Dexec.args="data/curated/cars.csv"
 * </pre>
 * Options: {@code --skip-nhtsa} (curated data only), {@code --refresh} (ignore saved NHTSA responses).
 * The database is the real catalogue, car_dealership, unless DB_URL names another (see DatabaseConfig); it must be a
 * REAL or TEST catalogue (refused on the demo fixtures). Saved responses go to data/raw/nhtsa.
 */
public final class ImportMain {

    private ImportMain() {
    }

    public static void main(String[] args) throws Exception {
        List<String> options = Arrays.asList(args);
        Path file = Path.of(options.stream().filter(a -> !a.startsWith("--")).findFirst()
                .orElse("data/curated/cars.csv"));
        if (!Files.exists(file)) {
            System.err.println("Curated file not found: " + file);
            System.exit(2);
        }

        ImportReport report = new ImportReport();
        CuratedCatalogueReader.Result curated = new CuratedCatalogueReader(LocalDate.now()).read(file);
        report.rejected(curated.rejected());

        DatabaseConfig database = new DatabaseConfig();
        try {
            new DatabaseMigrations(database.getDataSource()).requireUpToDate();   // checks only; never migrates
            CatalogueLoader loader = new CatalogueLoader(database.getDataSource());
            report.loaded(loader.load(curated.cars()));
            loader.unassessedIds().forEach(report::missing);
            if (!options.contains("--skip-nhtsa")) {
                NhtsaClient client = new NhtsaClient(new JavaHttpTransport(Duration.ofMillis(1500)),
                        new RawResponseStore(Path.of("data/raw/nhtsa"), options.contains("--refresh")));
                new NhtsaImporter(client, database.getDataSource()).run(curated.cars(), report);
            }
        } catch (IllegalStateException e) {
            System.err.println("Not imported: " + e.getMessage());
            System.exit(1);
        } finally {
            database.close();
        }
        System.out.print(report.toText());
    }
}
