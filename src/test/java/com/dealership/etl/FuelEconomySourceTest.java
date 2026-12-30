package com.dealership.etl;

import com.dealership.etl.FuelEconomySourceManifest.Source;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static com.dealership.etl.VehiclesCsvFixture.gasoline;
import static com.dealership.etl.VehiclesCsvFixture.lines;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The committed manifest and the file checks made before anything is read. */
class FuelEconomySourceTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    // --- The committed manifest ---

    @Test
    void theCommittedManifestRecordsTheApprovedArchivedSnapshot() {
        Source s = FuelEconomySourceManifest.read(FuelEconomySourceManifest.DEFAULT_PATH)
                .source("fueleconomy-gov-vehicles-2026-11-29");
        // FUEL_ECONOMY_DATA_SOURCES.md section 6
        assertEquals("5aedc6ba26b38ffbfa7c5995a3c686b51af7151b7becc63e350a4d94ca4e25b4", s.sha256());
        assertEquals(2233015, s.sizeBytes());
        assertEquals("b8d177982bdee2decec93e06f83dfbae00bb791fcacb3ecac265447e0c59c23a", s.entrySha256());
        assertEquals(21950673, s.entrySizeBytes());
        assertEquals("FUELECONOMY_GOV_ARCHIVED", s.sourceKind());
        assertEquals("https://web.archive.org/web/20261129155802id_/https://www.fueleconomy.gov/feg/epadata/"
                + "vehicles.csv.zip", s.archivedUrl());
        assertEquals(Instant.parse("2026-11-29T15:58:02Z"), s.snapshotAt());
        assertEquals(LocalDate.of(2026, 11, 20), s.sourceStatedDate());
        assertEquals("DEVELOPMENT_ONLY", s.approvedUse());
        assertEquals(Path.of("data/raw/fueleconomy/vehicles.csv.zip"), s.file());
        // Owner, 2026-12-30: MY2027 PRELIMINARY as the download page labels it; every other year NOT_STATED
        assertEquals("PRELIMINARY", s.statusOf(2027).status());
        for (int year : new int[] {1984, 1998, 2024, 2026}) {
            assertEquals("NOT_STATED", s.statusOf(year).status(), "MY" + year);
        }
    }

    @Test
    void anUnknownKeyIsRefusedByName() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> FuelEconomySourceManifest.read(FuelEconomySourceManifest.DEFAULT_PATH).source("nope"));
        assertTrue(e.getMessage().contains("No source 'nope'"), e.getMessage());
    }

    @Test
    void everyProblemOfAnEntryIsListedAtOnce() throws Exception {
        ObjectNode entry = validEntry();
        entry.remove("limitations");
        entry.put("sha256", "ABC");
        entry.put("approvedUse", "PRODUCTION");
        entry.put("format", "EPA_TRENDS_CSV");
        ((ObjectNode) entry.path("yearStatus").path("default")).put("status", "FINALISH");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> parse(entry));
        for (String expected : List.of("missing limitations", "not a lower-case SHA-256: ABC",
                "approvedUse must be DEVELOPMENT_ONLY", "unsupported format EPA_TRENDS_CSV", "unknown status FINALISH")) {
            assertTrue(e.getMessage().contains(expected), expected + " in " + e.getMessage());
        }
    }

    @Test
    void anArchivedSourceNeedsItsSnapshotAndALiveOneDoesNot() throws Exception {
        ObjectNode archived = validEntry();
        archived.remove("snapshotAt");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> parse(archived));
        assertTrue(e.getMessage().contains("missing snapshotAt"), e.getMessage());

        ObjectNode live = validEntry();
        live.put("sourceKind", "FUELECONOMY_GOV_LIVE");
        live.remove("snapshotAt");
        live.remove("archivedUrl");
        Source s = parse(live).source("k");
        assertNull(s.snapshotAt());
        assertNull(s.archivedUrl());
    }

    private static FuelEconomySourceManifest parse(ObjectNode entry) {
        ObjectNode root = JSON.createObjectNode();
        root.putArray("sources").add(entry);
        return FuelEconomySourceManifest.parse(root);
    }

    private static ObjectNode validEntry() throws Exception {
        return (ObjectNode) JSON.readTree("""
                {"key": "k", "format": "FUELECONOMY_GOV_VEHICLES_CSV", "sourceKind": "FUELECONOMY_GOV_ARCHIVED",
                 "originalUrl": "https://example.org/a.zip", "archivedUrl": "https://example.org/archive/a.zip",
                 "snapshotAt": "2026-11-29T15:58:02Z", "file": "a.zip",
                 "sha256": "0000000000000000000000000000000000000000000000000000000000000000", "sizeBytes": 1,
                 "entry": "vehicles.csv",
                 "entrySha256": "1111111111111111111111111111111111111111111111111111111111111111",
                 "entrySizeBytes": 1, "retrievedAt": "2026-12-30T07:33:52Z", "sourceStatedDate": "2026-11-20",
                 "approvedUse": "DEVELOPMENT_ONLY", "limitations": "l", "notes": "n",
                 "yearStatus": {"checkedAt": "2026-12-28T21:10:00Z",
                                "default": {"status": "NOT_STATED", "evidence": "e"},
                                "years": {"2027": {"status": "PRELIMINARY", "evidence": "e"}}}}""");
    }

    // --- The file checks ---

    @Test
    void theRecordedFileIsReadAfterBothChecksumsMatch(@TempDir Path dir) throws Exception {
        List<String> lines = lines(gasoline("1", 2024));
        Path zip = VehiclesCsvFixture.zip(dir, lines);
        assertEquals(lines, FuelEconomySourceFile.readVerified(VehiclesCsvFixture.source(zip, lines), zip));
    }

    @Test
    void anyOtherFileIsRefusedBeforeItIsRead(@TempDir Path dir) throws Exception {
        List<String> lines = lines(gasoline("1", 2024));
        Path zip = VehiclesCsvFixture.zip(dir, lines);
        Source recorded = VehiclesCsvFixture.source(zip, lines);
        Files.write(zip, VehiclesCsvFixture.csvBytes(lines(gasoline("2", 2024))));   // replaced by another file

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> FuelEconomySourceFile.readVerified(recorded, zip));
        assertTrue(e.getMessage().contains("not the recorded file"), e.getMessage());
    }

    @Test
    void aSameSizeFileWithAnotherChecksumIsRefused(@TempDir Path dir) throws Exception {
        List<String> lines = lines(gasoline("1", 2024));
        Path zip = VehiclesCsvFixture.zip(dir, lines);
        Source recorded = VehiclesCsvFixture.source(zip, lines);
        byte[] bytes = Files.readAllBytes(zip);
        bytes[bytes.length - 1] ^= 1;
        Files.write(zip, bytes);

        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> FuelEconomySourceFile.readVerified(recorded, zip));
        assertTrue(e.getMessage().contains("has SHA-256"), e.getMessage());
    }

    @Test
    void theEntryIsCheckedToo(@TempDir Path dir) throws Exception {
        List<String> lines = lines(gasoline("1", 2024));
        Path zip = VehiclesCsvFixture.zip(dir, lines);
        Source entryDiffers = withEntrySha(VehiclesCsvFixture.source(zip, lines), "f".repeat(64));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> FuelEconomySourceFile.readVerified(entryDiffers, zip));
        assertTrue(e.getMessage().startsWith("entry vehicles.csv has SHA-256"), e.getMessage());

        Path other = dir.resolve("other.zip");
        try (OutputStream out = Files.newOutputStream(other); ZipOutputStream z = new ZipOutputStream(out)) {
            z.putNextEntry(new ZipEntry("something-else.csv"));
            z.write(VehiclesCsvFixture.csvBytes(lines));
            z.closeEntry();
        }
        byte[] otherBytes = Files.readAllBytes(other);
        Source pointsAtOther = new Source("k", FuelEconomySourceManifest.VEHICLES_CSV, "FUELECONOMY_GOV_ARCHIVED",
                "u", "a", Instant.EPOCH, other, FuelEconomySourceFile.sha256(otherBytes), otherBytes.length,
                "vehicles.csv", "0".repeat(64), 1, Instant.EPOCH, null, "DEVELOPMENT_ONLY", "l", "n", Instant.EPOCH,
                null, java.util.Map.of());
        e = assertThrows(IllegalStateException.class, () -> FuelEconomySourceFile.readVerified(pointsAtOther, other));
        assertTrue(e.getMessage().endsWith("has no entry vehicles.csv"), e.getMessage());
    }

    @Test
    void aMissingFileSaysToDownloadItFirst(@TempDir Path dir) throws Exception {
        List<String> lines = lines(gasoline("1", 2024));
        Source s = VehiclesCsvFixture.source(VehiclesCsvFixture.zip(dir, lines), lines);
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> FuelEconomySourceFile.readVerified(s, dir.resolve("absent.zip")));
        assertTrue(e.getMessage().contains("download it first"), e.getMessage());
    }

    private static Source withEntrySha(Source s, String sha) {
        return new Source(s.key(), s.format(), s.sourceKind(), s.originalUrl(), s.archivedUrl(), s.snapshotAt(),
                s.file(), s.sha256(), s.sizeBytes(), s.entry(), sha, s.entrySizeBytes(), s.retrievedAt(),
                s.sourceStatedDate(), s.approvedUse(), s.limitations(), s.notes(), s.yearStatusCheckedAt(),
                s.defaultYearStatus(), s.yearStatuses());
    }
}
