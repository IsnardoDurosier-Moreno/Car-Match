package com.dealership.repository;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Keeps sql/join_practice.sql honest: every query must still run against the current schema and seed data,
 * and every "-- expect: N rows" line must match the real row count. One test per query (Q1, Q2, ...).
 * Uses the throwaway {@link TestDatabase}; skipped when no PostgreSQL is reachable.
 */
class JoinPracticeTest {

    private static final Path FILE = Path.of("sql/join_practice.sql");
    private static final Pattern QUERY_HEADER = Pattern.compile("(?m)^-- (Q\\d+)\\.");
    private static final Pattern EXPECT = Pattern.compile("(?m)^-- expect: (\\d+) rows?$");

    @TestFactory
    List<DynamicTest> everyPracticeQueryRunsAndReturnsTheDocumentedRowCount() throws Exception {
        String sql = Files.readString(FILE, StandardCharsets.UTF_8);
        List<DynamicTest> tests = new ArrayList<>();

        Matcher header = QUERY_HEADER.matcher(sql);
        List<Integer> starts = new ArrayList<>();
        List<String> names = new ArrayList<>();
        while (header.find()) {
            starts.add(header.start());
            names.add(header.group(1));
        }
        assertFalse(starts.isEmpty(), "no '-- Qn.' queries found in " + FILE);

        for (int i = 0; i < starts.size(); i++) {
            int end = i + 1 < starts.size() ? starts.get(i + 1) : sql.length();
            String block = sql.substring(starts.get(i), end);
            Matcher expect = EXPECT.matcher(block);
            Integer expectedRows = expect.find() ? Integer.valueOf(expect.group(1)) : null;
            String name = names.get(i); // lambdas can only capture effectively final variables, not i

            tests.add(DynamicTest.dynamicTest(name, () -> {
                String skipReason = TestDatabase.skipReason();
                assumeTrue(skipReason == null, () -> skipReason);
                int rows = countRows(block);
                if (expectedRows != null) {
                    assertEquals(expectedRows.intValue(), rows, name + " row count");
                }
            }));
        }
        return tests;
    }

    /** Runs one query (comments included; PostgreSQL ignores them) and counts the rows it returns. */
    private static int countRows(String query) throws Exception {
        try (Connection c = TestDatabase.connect();
             Statement stmt = c.createStatement();
             ResultSet rs = stmt.executeQuery(query.strip().replaceAll(";\\s*$", ""))) {
            int rows = 0;
            while (rs.next()) {
                rows++;
            }
            return rows;
        }
    }
}
