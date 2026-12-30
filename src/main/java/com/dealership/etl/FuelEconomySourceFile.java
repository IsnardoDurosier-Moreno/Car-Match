package com.dealership.etl;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * A saved source file, checked against its manifest entry before anything is read from it: the zip's size and
 * SHA-256, then the named CSV entry's size and SHA-256. Nothing is downloaded here: the file is fetched once by hand
 * (README) into the git-ignored data/raw/ folder.
 */
final class FuelEconomySourceFile {

    private FuelEconomySourceFile() {
    }

    /**
     * The entry's lines (CRLF or LF endings removed), after every check passed.
     *
     * @param file the zip, usually {@code source.file()} relative to the working directory
     * @throws IllegalStateException if the file is missing, or a size or checksum differs, or the entry is missing,
     *                               or the entry is not valid UTF-8
     */
    static List<String> readVerified(FuelEconomySourceManifest.Source source, Path file) {
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("Source file not found: " + file + " (download it first; see README, "
                    + "'Importing fuel economy')");
        }
        try {
            byte[] zip = Files.readAllBytes(file);
            check("file " + file, zip, source.sizeBytes(), source.sha256());
            byte[] entry = entry(zip, source.entry(), file);
            check("entry " + source.entry(), entry, source.entrySizeBytes(), source.entrySha256());
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(java.nio.ByteBuffer.wrap(entry)).toString();
            return text.lines().toList();
        } catch (CharacterCodingException e) {
            throw new IllegalStateException("Entry " + source.entry() + " is not valid UTF-8", e);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + file, e);
        }
    }

    private static void check(String what, byte[] bytes, long expectedSize, String expectedSha) {
        if (bytes.length != expectedSize) {
            throw new IllegalStateException(what + " is " + bytes.length + " bytes; the manifest says " + expectedSize
                    + ". Not imported: this is not the recorded file.");
        }
        String sha = sha256(bytes);
        if (!sha.equals(expectedSha)) {
            throw new IllegalStateException(what + " has SHA-256 " + sha + "; the manifest says " + expectedSha
                    + ". Not imported: this is not the recorded file.");
        }
    }

    private static byte[] entry(byte[] zip, String name, Path file) throws IOException {
        try (ZipInputStream in = new ZipInputStream(new java.io.ByteArrayInputStream(zip))) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                if (e.getName().equals(name)) {
                    return readAll(in);
                }
            }
        }
        throw new IllegalStateException(file + " has no entry " + name);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        return in.readAllBytes();
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
