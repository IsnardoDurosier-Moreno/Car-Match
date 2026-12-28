package com.dealership.config;

import org.flywaydb.core.api.MigrationInfo;

/**
 * Database schema commands, for the database named by DB_URL (see DatabaseConfig):
 * <pre>
 * mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="migrate"
 * </pre>
 * <ul>
 *   <li>{@code migrate}: apply every pending migration (the only command that changes a schema)</li>
 *   <li>{@code info}: list every migration and whether it is applied</li>
 *   <li>{@code validate}: check the schema is at the latest version, changing nothing</li>
 * </ul>
 */
public final class DatabaseMain {

    private DatabaseMain() {
    }

    public static void main(String[] args) {
        if (args.length != 1 || !args[0].matches("migrate|info|validate")) {
            System.err.println("Usage: DatabaseMain migrate | info | validate");
            System.exit(2);
        }
        DatabaseConfig database = new DatabaseConfig();
        try {
            DatabaseMigrations migrations = new DatabaseMigrations(database.getDataSource());
            switch (args[0]) {
                case "migrate" -> System.out.println("Applied " + migrations.migrate() + " migration(s).");
                case "info" -> {
                    for (MigrationInfo m : migrations.history()) {
                        System.out.printf("V%-4s %-40s %s%n", m.getVersion(), m.getDescription(), m.getState());
                    }
                }
                default -> {
                    migrations.requireUpToDate();
                    System.out.println("Schema is up to date.");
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
