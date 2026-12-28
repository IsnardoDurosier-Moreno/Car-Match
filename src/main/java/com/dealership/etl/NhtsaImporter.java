package com.dealership.etl;

import com.dealership.repository.RepositoryException;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Fetches NHTSA recall and complaint counts for the curated cars and stores the successful ones in
 * {@code nhtsa_counts}. A failed request stores nothing (an earlier count, if any, is left as it was) and is
 * listed in the report. Each distinct (make, NHTSA name, year) is requested once, even if several trims share it.
 */
public class NhtsaImporter {

    private static final String UPSERT_COUNT = """
            INSERT INTO nhtsa_counts (make_id, kind, nhtsa_model, model_year, record_count, fetched_at)
            SELECT id, ?, ?, ?, ?, ? FROM makes WHERE name = ?
            ON CONFLICT (make_id, kind, nhtsa_model, model_year) DO UPDATE
              SET record_count = EXCLUDED.record_count, fetched_at = EXCLUDED.fetched_at""";

    private final NhtsaClient client;
    private final DataSource dataSource;

    public NhtsaImporter(NhtsaClient client, DataSource dataSource) {
        this.client = client;
        this.dataSource = dataSource;
    }

    private record Key(String make, String model, int year) {
        @Override
        public String toString() {
            return year + " " + make + " " + model;
        }
    }

    public void run(List<CuratedCar> cars, ImportReport report) {
        Set<Key> recallKeys = new LinkedHashSet<>();
        Set<Key> complaintKeys = new LinkedHashSet<>();
        for (CuratedCar car : cars) {
            if (car.nhtsaRecallsModel() == null) {
                report.missing(car.id() + ": no nhtsa_recalls_model, recalls not fetched");
            } else {
                recallKeys.add(new Key(car.make(), car.nhtsaRecallsModel(), car.year()));
            }
            if (car.nhtsaComplaintsModel() == null) {
                report.missing(car.id() + ": no nhtsa_complaints_model, complaints not fetched");
            } else {
                complaintKeys.add(new Key(car.make(), car.nhtsaComplaintsModel(), car.year()));
            }
        }

        for (Key key : recallKeys) {
            store("RECALLS", key, client.recallCount(key.make(), key.model(), key.year()), report);
        }

        Map<String, Fetch<Set<String>>> indexes = new HashMap<>();   // one index request per make and year
        for (Key key : complaintKeys) {
            Fetch<Set<String>> index = indexes.computeIfAbsent(key.make() + "|" + key.year(),
                    k -> client.complaintModelNames(key.make(), key.year()));
            if (index instanceof Fetch.Failed<Set<String>> failed) {
                report.nhtsaFailure("complaints " + key, "could not read NHTSA's model index: " + failed.reason());
            } else if (!((Fetch.Ok<Set<String>>) index).value().contains(key.model().toUpperCase(Locale.ROOT))) {
                report.nhtsaFailure("complaints " + key, "\"" + key.model()
                        + "\" is not in NHTSA's complaint index for that make and year (fix nhtsa_complaints_model)");
            } else {
                store("COMPLAINTS", key, client.complaintCount(key.make(), key.model(), key.year()), report);
            }
        }
    }

    private void store(String kind, Key key, Fetch<Integer> count, ImportReport report) {
        if (count instanceof Fetch.Failed<Integer> failed) {
            report.nhtsaFailure(kind.toLowerCase(Locale.ROOT) + " " + key, failed.reason());
            return;
        }
        int value = ((Fetch.Ok<Integer>) count).value();
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(UPSERT_COUNT)) {
            stmt.setString(1, kind);
            stmt.setString(2, key.model().toUpperCase(Locale.ROOT));
            stmt.setInt(3, key.year());
            stmt.setInt(4, value);
            stmt.setTimestamp(5, Timestamp.from(Instant.now()));
            stmt.setString(6, key.make());
            if (stmt.executeUpdate() != 1) {
                report.nhtsaFailure(kind.toLowerCase(Locale.ROOT) + " " + key, "make not in the catalogue");
                return;
            }
            report.nhtsaCountWritten();
        } catch (SQLException e) {
            throw new RepositoryException("Failed to store NHTSA " + kind + " count for " + key, e);
        }
    }
}
