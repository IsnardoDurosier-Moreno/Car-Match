package com.dealership.etl;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

/**
 * Keeps the body of every successful response on disk (e.g. {@code data/raw/nhtsa/complaints/honda_civic_sedan_2024.json}),
 * so a re-run reads the saved copy instead of calling the source again, and the raw data can be inspected later.
 * Only successful responses are saved: a failure is retried on the next run.
 */
public class RawResponseStore {

    private final Path root;
    private final boolean refresh;

    /** @param refresh true to ignore saved copies and fetch again (the new copies replace the old) */
    public RawResponseStore(Path root, boolean refresh) {
        this.root = root;
        this.refresh = refresh;
    }

    Optional<String> read(String kind, String key) {
        Path file = file(kind, key);
        if (refresh || !Files.exists(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read saved response " + file, e);
        }
    }

    void write(String kind, String key, String body) {
        Path file = file(kind, key);
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, body, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not save response " + file, e);
        }
    }

    /** "Honda", "CIVIC SEDAN", "2024" -> honda_civic_sedan_2024.json: safe on every file system. */
    private Path file(String kind, String key) {
        String name = key.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
        return root.resolve(kind).resolve(name + ".json");
    }
}
