package com.dealership.etl;

import java.util.ArrayList;
import java.util.List;

/** What an import did: loaded, rejected (with reasons), failed requests, and data still missing. */
public class ImportReport {

    private final List<CuratedCatalogueReader.RejectedRow> rejectedRows = new ArrayList<>();
    private final List<String> nhtsaFailures = new ArrayList<>();
    private final List<String> missing = new ArrayList<>();
    private CatalogueLoader.LoadResult loadResult;
    private int nhtsaCountsWritten;

    void rejected(List<CuratedCatalogueReader.RejectedRow> rows) {
        rejectedRows.addAll(rows);
    }

    void loaded(CatalogueLoader.LoadResult result) {
        loadResult = result;
    }

    void nhtsaCountWritten() {
        nhtsaCountsWritten++;
    }

    void nhtsaFailure(String what, String reason) {
        nhtsaFailures.add(what + ": " + reason);
    }

    void missing(String what) {
        missing.add(what);
    }

    public List<CuratedCatalogueReader.RejectedRow> rejectedRows() {
        return List.copyOf(rejectedRows);
    }

    public List<String> nhtsaFailures() {
        return List.copyOf(nhtsaFailures);
    }

    public List<String> missing() {
        return List.copyOf(missing);
    }

    public int nhtsaCountsWritten() {
        return nhtsaCountsWritten;
    }

    public CatalogueLoader.LoadResult loadResult() {
        return loadResult;
    }

    public String toText() {
        StringBuilder out = new StringBuilder("=== Import report ===\n");
        if (loadResult != null) {
            out.append("Cars loaded: ").append(loadResult.inserted()).append(" new, ")
                    .append(loadResult.updated()).append(" updated\n");
        }
        out.append("Rows rejected: ").append(rejectedRows.size()).append('\n');
        for (CuratedCatalogueReader.RejectedRow row : rejectedRows) {
            out.append("  line ").append(row.line()).append(row.id() == null ? "" : " (" + row.id() + ")")
                    .append(": ").append(String.join("; ", row.problems())).append('\n');
        }
        out.append("NHTSA counts written: ").append(nhtsaCountsWritten).append('\n');
        out.append("NHTSA requests failed (nothing stored for these): ").append(nhtsaFailures.size()).append('\n');
        nhtsaFailures.forEach(f -> out.append("  ").append(f).append('\n'));
        out.append("Missing data: ").append(missing.size()).append('\n');
        missing.forEach(m -> out.append("  ").append(m).append('\n'));
        return out.toString();
    }
}
