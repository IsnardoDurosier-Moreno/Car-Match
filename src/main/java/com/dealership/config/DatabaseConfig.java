package com.dealership.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import javax.sql.DataSource;

public class DatabaseConfig {

    private final HikariDataSource dataSource;

    public DatabaseConfig() {
        this(fromEnvironment());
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

    private static DbSettings fromEnvironment() {
        String url = getenv("DB_URL", "jdbc:postgresql://localhost:5432/car_dealership");
        String user = getenv("DB_USER", "postgres");
        String password = getenv("DB_PASSWORD", "postgres");
        return new DbSettings(url, user, password);
    }

    private static String getenv(String key, String defaultValue) {
        String value = System.getenv(key);
        return value != null && !value.isBlank() ? value : defaultValue;
    }

    public record DbSettings(String jdbcUrl, String username, String password) {}
}
