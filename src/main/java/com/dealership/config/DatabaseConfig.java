package com.dealership.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.postgresql.ds.PGSimpleDataSource;

import javax.sql.DataSource;
import java.util.function.Function;

/**
 * A connection pool for one database. DB_URL, DB_USER and DB_PASSWORD come from the environment; when DB_URL is set
 * it always wins. DB_PASSWORD is required: there is no default password ({@link #fromEnvironment(String)}). Without it, each program has its own default database (decision D6):
 * <ul>
 *   <li>{@link #DatabaseConfig()}: the real catalogue, {@value #REAL_DATABASE}. Used by the import and publishing
 *       commands and DatabaseMain.</li>
 *   <li>{@link #demo()}: the made-up fixtures, {@value #DEMO_DATABASE}. Used by Main (and Spring, through
 *       application.properties).</li>
 * </ul>
 * Whatever the database, the writers also check its catalogue kind ({@link CatalogueInfo}), so a wrong DB_URL is
 * refused rather than trusted.
 * <p>
 * The application's pools ({@link #DatabaseConfig()}, {@link #demo()}) run every statement as the database role
 * {@value #APPLICATION_ROLE} (V5): each pooled connection starts with {@code SET ROLE}. That role can't write the
 * fuel-economy history or the migration history. Before the pool opens, an owner connection checks that the schema
 * is up to date, so a database that isn't at V5 yet is reported as such. DatabaseMain (migrations, catalogue kind)
 * keeps the owner login ({@link #DatabaseConfig(DbSettings)}). SET ROLE lowers the privileges of a session the
 * owner login opened; it is not a separate login, so it guards against mistakes rather than a hostile client.
 */
public class DatabaseConfig {

    /** The application's database role, created by V5. */
    public static final String APPLICATION_ROLE = "carmatch_app";
    /** Run on every new pooled connection of an application pool. */
    public static final String SET_APPLICATION_ROLE = "SET ROLE " + APPLICATION_ROLE;

    public static final String REAL_DATABASE = "car_dealership";
    public static final String DEMO_DATABASE = "car_dealership_demo";
    private static final String SERVER = "jdbc:postgresql://localhost:5432/";

    private final HikariDataSource dataSource;

    /** The real catalogue, unless DB_URL names another database. */
    public DatabaseConfig() {
        this(fromEnvironment(REAL_DATABASE), true);
    }

    /** The demo fixtures, unless DB_URL names another database. */
    public static DatabaseConfig demo() {
        return new DatabaseConfig(fromEnvironment(DEMO_DATABASE), true);
    }

    /** An owner pool: for DatabaseMain (schema changes and catalogue setup) only. */
    public DatabaseConfig(DbSettings settings) {
        this(settings, false);
    }

    /**
     * @param applicationRole run every statement as {@value #APPLICATION_ROLE}; the schema must be up to date
     * @throws IllegalStateException (application pools) if the schema is not up to date
     */
    public DatabaseConfig(DbSettings settings, boolean applicationRole) {
        if (applicationRole) {
            new DatabaseMigrations(ownerDataSource(settings.jdbcUrl(), settings.username(), settings.password()))
                    .requireUpToDate();
        }
        HikariConfig config = new HikariConfig();
        if (applicationRole) {
            config.setConnectionInitSql(SET_APPLICATION_ROLE);
        }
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

    /** A plain, unpooled owner connection source, for checks made before an application pool opens. */
    static DataSource ownerDataSource(String jdbcUrl, String username, String password) {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setURL(jdbcUrl);
        dataSource.setUser(username);
        dataSource.setPassword(password);
        return dataSource;
    }

    /**
     * DB_URL if set, otherwise the named database on the local server; DB_USER (default postgres). DB_PASSWORD has no
     * default: without it this refuses (a missing secret stops the program instead of trying a well-known password).
     *
     * @throws IllegalStateException if DB_PASSWORD is not set or blank
     */
    public static DbSettings fromEnvironment(String defaultDatabase) {
        return fromEnvironment(defaultDatabase, System::getenv);
    }

    /** As {@link #fromEnvironment(String)}, reading the variables from {@code env} (tests). */
    static DbSettings fromEnvironment(String defaultDatabase, Function<String, String> env) {
        String url = getenv(env, "DB_URL", SERVER + defaultDatabase);
        String user = getenv(env, "DB_USER", "postgres");
        String password = requirePassword(env.apply("DB_PASSWORD"), "the commands need it to connect to the database");
        return new DbSettings(url, user, password);
    }

    /**
     * The password itself, or a refusal naming what needs it. Shared by the commands and the Spring app.
     *
     * @throws IllegalStateException if {@code password} is null or blank
     */
    public static String requirePassword(String password, String needs) {
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("DB_PASSWORD is not set; " + needs);
        }
        return password;
    }

    private static String getenv(Function<String, String> env, String key, String defaultValue) {
        String value = env.apply(key);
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
