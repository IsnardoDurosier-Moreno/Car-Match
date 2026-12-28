package com.dealership.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import javax.sql.DataSource;

/**
 * A connection pool for one database. DB_URL, DB_USER and DB_PASSWORD come from the environment; when DB_URL is set
 * it always wins. Without it, each program has its own default database (decision D6):
 * <ul>
 *   <li>{@link #DatabaseConfig()}: the real catalogue, {@value #REAL_DATABASE}. Used by the import and publishing
 *       commands and DatabaseMain.</li>
 *   <li>{@link #demo()}: the made-up fixtures, {@value #DEMO_DATABASE}. Used by Main (and Spring, through
 *       application.properties).</li>
 * </ul>
 * Whatever the database, the writers also check its catalogue kind ({@link CatalogueInfo}), so a wrong DB_URL is
 * refused rather than trusted.
 */
public class DatabaseConfig {

    public static final String REAL_DATABASE = "car_dealership";
    public static final String DEMO_DATABASE = "car_dealership_demo";
    private static final String SERVER = "jdbc:postgresql://localhost:5432/";

    private final HikariDataSource dataSource;

    /** The real catalogue, unless DB_URL names another database. */
    public DatabaseConfig() {
        this(fromEnvironment(REAL_DATABASE));
    }

    /** The demo fixtures, unless DB_URL names another database. */
    public static DatabaseConfig demo() {
        return new DatabaseConfig(fromEnvironment(DEMO_DATABASE));
    }

    public DatabaseConfig(DbSettings settings) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(settings.jdbcUrl());
        config.setUsername(settings.username());
        config.setPassword(settings.password());
        config.setMaximumPoolSize(10);
        config.setPoolName("car-dealership-pool");
        this.dataSource = new HikariDataSource(config);
    }

    public DataSource getDataSource() {
        return dataSource;
    }

    public void close() {
        if (dataSource != null) {
            dataSource.close();
        }
    }

    /** DB_URL if set, otherwise the named database on the local server; DB_USER and DB_PASSWORD as usual. */
    public static DbSettings fromEnvironment(String defaultDatabase) {
        String url = getenv("DB_URL", SERVER + defaultDatabase);
        String user = getenv("DB_USER", "postgres");
        String password = getenv("DB_PASSWORD", "postgres");
        return new DbSettings(url, user, password);
    }

    private static String getenv(String key, String defaultValue) {
        String value = System.getenv(key);
        return value != null && !value.isBlank() ? value : defaultValue;
    }

    public record DbSettings(String jdbcUrl, String username, String password) {

        /** The same server and login, another database: the last path segment of the URL is replaced. */
        public DbSettings withDatabase(String database) {
            if (!database.matches("[a-z_]+")) {
                throw new IllegalArgumentException("Not a database name: " + database);
            }
            return new DbSettings(jdbcUrl.replaceAll("/[^/?]*(\\?.*)?$", "/" + database + "$1"), username, password);
        }

        /** The database name in the URL. */
        public String database() {
            return jdbcUrl.replaceAll("^.*/([^/?]*)(\\?.*)?$", "$1");
        }
    }
}
