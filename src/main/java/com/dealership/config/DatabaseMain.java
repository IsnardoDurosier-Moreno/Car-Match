package com.dealership.config;

import com.dealership.config.DatabaseConfig.DbSettings;
import org.flywaydb.core.api.MigrationInfo;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Database commands. By default they work on the real catalogue, {@value DatabaseConfig#REAL_DATABASE}, or on the
 * database DB_URL names (see DatabaseConfig); {@code --demo} picks {@value DatabaseConfig#DEMO_DATABASE} on the same
 * server instead.
 * <pre>
 * mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="migrate"
 * </pre>
 * <ul>
 *   <li>{@code migrate}: apply every pending migration (the only command that changes a schema)</li>
 *   <li>{@code info}: list every migration and whether it is applied, and the catalogue kind</li>
 *   <li>{@code validate}: check the schema is at the latest version and the kind is set, changing nothing</li>
 *   <li>{@code init REAL|DEMO|TEST}: set the database's catalogue kind, once (see CatalogueInfo)</li>
 *   <li>{@code recreate-demo [--force]}: drop and rebuild {@value DatabaseConfig#DEMO_DATABASE} from the fixtures;
 *       refuses unless the existing one is a DEMO catalogue, and, without {@code --force}, while it holds
 *       fuel-economy mappings (see DemoCatalogue)</li>
 * </ul>
 */
public final class DatabaseMain {

    private static final String USAGE =
            "Usage: DatabaseMain migrate | info | validate | init REAL|DEMO|TEST [--demo]"
                    + "  or  DatabaseMain recreate-demo [--force]";

    private DatabaseMain() {
    }

    public static void main(String[] args) {
        List<String> words = new ArrayList<>(Arrays.asList(args));
        boolean demo = words.remove("--demo");
        boolean force = words.remove("--force");
        String command = words.isEmpty() ? "" : words.get(0);
        boolean valid = switch (command) {
            case "migrate", "info", "validate" -> words.size() == 1;
            case "init" -> words.size() == 2 && words.get(1).matches("REAL|DEMO|TEST");
            case "recreate-demo" -> words.size() == 1 && !demo;
            default -> false;
        } && (!force || command.equals("recreate-demo"));
        if (!valid) {
            System.err.println(USAGE);
            System.exit(2);
        }

        DbSettings settings = DatabaseConfig.fromEnvironment(DatabaseConfig.REAL_DATABASE);
        if (demo || command.equals("recreate-demo")) {
            settings = settings.withDatabase(DatabaseConfig.DEMO_DATABASE);
        }
        if (command.equals("recreate-demo")) {
            try {
                int cars = DemoCatalogue.recreate(settings, force);
                System.out.println("Rebuilt " + settings.database() + ": " + cars + " demo cars.");
            } catch (Exception e) {
                System.err.println("Not rebuilt: " + e.getMessage());
                System.exit(1);
            }
            return;
        }

        DatabaseConfig database = new DatabaseConfig(settings);
        try {
            DatabaseMigrations migrations = new DatabaseMigrations(database.getDataSource());
            switch (command) {
                case "migrate" -> System.out.println(settings.database() + ": applied " + migrations.migrate()
                        + " migration(s).");
                case "info" -> {
                    for (MigrationInfo m : migrations.history()) {
                        System.out.printf("V%-4s %-40s %s%n", m.getVersion(), m.getDescription(), m.getState());
                    }
                    if (migrations.problems().isEmpty()) {
                        System.out.println(settings.database() + ": catalogue kind "
                                + CatalogueInfo.read(database.getDataSource()).map(Enum::name)
                                        .orElse("not set (run DatabaseMain init)"));
                    }
                }
                case "init" -> {
                    migrations.requireUpToDate();
                    CatalogueInfo.Kind kind = CatalogueInfo.Kind.valueOf(words.get(1));
                    CatalogueInfo.init(database.getDataSource(), kind);
                    System.out.println(settings.database() + " is now a " + kind + " catalogue.");
                }
                default -> {
                    migrations.requireUpToDate();
                    CatalogueInfo.Kind kind = CatalogueInfo.require(database.getDataSource(), "validate",
                            CatalogueInfo.Kind.values());
                    System.out.println(settings.database() + ": schema is up to date; " + kind + " catalogue.");
                }
            }
        } catch (RuntimeException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        } finally {
            database.close();
        }
    }
}
