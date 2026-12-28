package com.dealership.etl;

import com.dealership.repository.TestDatabase;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Shared setup for the importer's database tests. */
final class EtlTestData {

    private EtlTestData() {
    }

    /** A fresh empty database (schema only), or the test is skipped when PostgreSQL isn't available. */
    static DataSource freshDatabase() throws Exception {
        String skip = TestDatabase.skipReason();
        assumeTrue(skip == null, () -> skip);
        return TestDatabase.freshDatabase("car_dealership_etl_test");
    }

    /** Curated cars parsed from rows like CuratedCatalogueReaderTest.VALID (made-up values). */
    static List<CuratedCar> cars(String... rows) {
        List<String> lines = new ArrayList<>(List.of(CuratedCatalogueReaderTest.HEADER));
        lines.addAll(List.of(rows));
        CuratedCatalogueReader.Result result = new CuratedCatalogueReader(LocalDate.of(2026, 12, 27)).parse(lines);
        if (!result.rejected().isEmpty()) {
            throw new AssertionError("test rows rejected: " + result.rejected());
        }
        return result.cars();
    }

    static final String CIVIC = CuratedCatalogueReaderTest.VALID;
    static final String CIVIC_HATCH = CIVIC.replace("t-civic-sport-2024", "t-civic-hatch-2024")
            .replace(",Sport,SEDAN,", ",Sport Hatchback,HATCHBACK,").replace(",CIVIC SEDAN,", ",CIVIC HATCHBACK,");

    /** One value from the database, as text (null stays null). */
    static String query(DataSource db, String sql) throws Exception {
        try (Connection c = db.getConnection(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            return rs.next() ? rs.getString(1) : "(no row)";
        }
    }

    static void execute(DataSource db, String sql) throws Exception {
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }
}
