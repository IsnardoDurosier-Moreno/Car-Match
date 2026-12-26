package com.dealership.repository;

import com.dealership.model.Car;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Proves there is one source of seed data: cars.csv read by Java ({@link CarSeedData}) and cars.csv
 * loaded into PostgreSQL then read back through {@link JdbcCarRepository} describe exactly the same cars.
 * <p>
 * Every field is compared except the id: in-memory ids are "c001"-style, database ids are trim numbers.
 * Making them consistent is Stage 3. Skipped when no PostgreSQL is reachable (see {@link TestDatabase}).
 */
class SeedConsistencyTest {

    private JdbcCarRepository repository;

    @BeforeEach
    void setUp() throws Exception {
        String skipReason = TestDatabase.skipReason();
        assumeTrue(skipReason == null, () -> skipReason);
        repository = new JdbcCarRepository(TestDatabase.dataSource());
    }

    @Test
    void databaseAndInMemoryHaveTheSameCars() {
        Map<String, String> inMemory = describeAll(CarSeedData.createSeedCars());
        Map<String, String> database = describeAll(repository.findAll());

        assertEquals(44, database.size());
        assertEquals(inMemory.keySet(), database.keySet(), "same catalogue entries");
        assertEquals(inMemory, database, "same values for every entry");
    }

    /** Catalogue key (make|model|year|trim) to every other field except the id. */
    private static Map<String, String> describeAll(List<Car> cars) {
        Map<String, String> byKey = new TreeMap<>(); // sorted, so a failure diff is readable
        for (Car c : cars) {
            String key = c.getMake() + "|" + c.getModel() + "|" + c.getYear() + "|" + c.getTrim();
            String fields = String.join(", ",
                    "body=" + c.getBodyStyle(),
                    "msrp=" + plain(c.getMsrp()),
                    "used=" + plain(c.getUsedMarketValue()),
                    "hp=" + c.getHorsepower(),
                    "mpg=" + c.getMpgCity() + "/" + c.getMpgHighway(),
                    "reliability=" + c.getReliabilityScore(),
                    "drivetrain=" + c.getDrivetrain(),
                    "cylinders=" + c.getEngineCylinders(),
                    "transmission=" + c.getTransmission(),
                    "aftermarket=" + c.getAftermarketSupport(),
                    "discontinued=" + c.isDiscontinuedMake(),
                    "cargo=" + c.getCargoCapacityLbs(),
                    "seats=" + c.getSeatingCapacity());
            byKey.put(key, fields);
        }
        return byKey;
    }

    /** 24500 (CSV) and 24500.00 (DECIMAL column) are the same price. */
    private static String plain(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }
}
