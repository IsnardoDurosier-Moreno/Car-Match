package com.dealership.config;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** There is no default database password: the commands refuse without DB_PASSWORD (Stage 6 item 3). */
class DatabasePasswordTest {

    private static final String REFUSED =
            "DB_PASSWORD is not set; the commands need it to connect to the database";

    @Test
    void theCommandsRefuseWithoutAPassword() {
        assertAll(
                () -> assertEquals(REFUSED, assertThrows(IllegalStateException.class,
                        () -> DatabaseConfig.fromEnvironment("car_dealership", Map.<String, String>of()::get))
                        .getMessage(), "not set"),
                () -> assertEquals(REFUSED, assertThrows(IllegalStateException.class,
                        () -> DatabaseConfig.fromEnvironment("car_dealership", Map.of("DB_PASSWORD", "  ")::get))
                        .getMessage(), "blank"));
    }

    @Test
    void theSetPasswordIsUsedAndTheOtherSettingsKeepTheirDefaults() {
        DatabaseConfig.DbSettings settings =
                DatabaseConfig.fromEnvironment("car_dealership", Map.of("DB_PASSWORD", "secret")::get);

        assertEquals(new DatabaseConfig.DbSettings("jdbc:postgresql://localhost:5432/car_dealership", "postgres",
                "secret"), settings);
    }

    @Test
    void theRefusalNamesWhatNeedsThePassword() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> DatabaseConfig.requirePassword(null, "the app needs it"));
        assertEquals("DB_PASSWORD is not set; the app needs it", e.getMessage());
        assertEquals("secret", DatabaseConfig.requirePassword("secret", "the app needs it"));
    }

    @Test
    void theAppsSettingsHaveNoDefaultPassword() throws IOException {
        Properties properties = new Properties();
        try (InputStream in = getClass().getResourceAsStream("/application.properties")) {
            properties.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
        }
        // "${DB_PASSWORD:}" = empty when DB_PASSWORD is missing; AppConfig then refuses in JDBC mode.
        assertEquals("${DB_PASSWORD:}", properties.getProperty("spring.datasource.password"));
    }
}
