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
            @Value("${spring.datasource.url:jdbc:postgresql://localhost:5432/car_dealership}") String jdbcUrl,
            @Value("${spring.datasource.username:postgres}") String username,
            @Value("${spring.datasource.password:postgres}") String password) {
        CarRepository source = "jdbc".equalsIgnoreCase(repositoryType)
                ? new JdbcCarRepository(createDataSource(jdbcUrl, username, password))
                : new InMemoryCarRepository();
        // Dealership policy applies to every car the app can return, whatever the data source.
        return new ExcludedMakesCarRepository(source, DealershipPolicy.EXCLUDED_MAKES);
    }

    @Bean
    RecommendationEngine recommendationEngine(CarRepository carRepository) {
        return new RecommendationEngine(carRepository, new CarFilter(), new RecommendationScorer());
    }

    private DataSource createDataSource(String jdbcUrl, String username, String password) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(username);
        config.setPassword(password);
        config.setMaximumPoolSize(10);
        config.setPoolName("car-dealership-pool");
        return new HikariDataSource(config);
    }
}
