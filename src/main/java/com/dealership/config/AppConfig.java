package com.dealership.config;

import com.dealership.filter.CarFilter;
import com.dealership.policy.DealershipPolicy;
import com.dealership.repository.CarRepository;
import com.dealership.repository.ExcludedMakesCarRepository;
import com.dealership.repository.InMemoryCarRepository;
import com.dealership.repository.JdbcCarRepository;
import com.dealership.scoring.RecommendationScorer;
import com.dealership.service.RecommendationEngine;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

@Configuration
public class AppConfig {

    @Bean
    CarRepository carRepository(
            @Value("${dealership.repository.type:inmemory}") String repositoryType,
            @Value("${spring.datasource.url:jdbc:postgresql://localhost:5432/car_dealership_demo}") String jdbcUrl,
            @Value("${spring.datasource.username:postgres}") String username,
            @Value("${spring.datasource.password:}") String password) {
        // No default password: in JDBC mode a missing DB_PASSWORD stops start-up (the in-memory mode needs none).
        CarRepository source = "jdbc".equalsIgnoreCase(repositoryType)
                ? new JdbcCarRepository(checkedDataSource(jdbcUrl, username, DatabaseConfig.requirePassword(password,
                        "the app needs it to connect to the database (REPOSITORY_TYPE=jdbc)")))
                : new InMemoryCarRepository();
        // Dealership policy applies to every car the app can return, whatever the data source.
        return new ExcludedMakesCarRepository(source, DealershipPolicy.EXCLUDED_MAKES);
    }

    @Bean
    RecommendationEngine recommendationEngine(CarRepository carRepository) {
        return new RecommendationEngine(carRepository, new CarFilter(), new RecommendationScorer());
    }

    /**
     * The app refuses to start on a database whose schema is not at the latest migration, or whose catalogue kind is
     * not set (DatabaseMain init). It only checks: schema changes are made by DatabaseMain migrate, never by starting
     * the app (Stage 5 exception to "Spring waits for Stage 6"; see ARCHITECTURE.md, Migrations).
     */
    private DataSource checkedDataSource(String jdbcUrl, String username, String password) {
        // Checked with an owner connection first: the application role can't read a database that isn't at V5.
        new DatabaseMigrations(DatabaseConfig.ownerDataSource(jdbcUrl, username, password)).requireUpToDate();
        HikariDataSource dataSource = createDataSource(jdbcUrl, username, password);
        try {
            new DatabaseMigrations(dataSource).requireUpToDate();
            CatalogueInfo.require(dataSource, "starting the app", CatalogueInfo.Kind.values());
        } catch (RuntimeException e) {
            dataSource.close();                 // don't leave a connection pool behind when refusing to start
            throw e;
        }
        return dataSource;
    }

    private HikariDataSource createDataSource(String jdbcUrl, String username, String password) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(10);
        config.setPoolName("car-dealership-pool");
        config.setConnectionInitSql(DatabaseConfig.SET_APPLICATION_ROLE);   // statements run as the application role
        return new HikariDataSource(config);
    }
}
