package com.dealership.etl;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.SocketTimeoutException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The success rules from DATA_SOURCES.md, on saved sample responses (no network): only HTTP 200 is success;
 * anything else, including NHTSA's "400 ... Results returned successfully", is a failure and never zero.
 */
class NhtsaClientTest {

    @TempDir
    Path tempDir;

    private static NhtsaClient client(FakeTransport http) {
        return new NhtsaClient(http, null);   // no saved copies
    }

    private static String reason(Fetch<?> fetch) {
        return assertInstanceOf(Fetch.Failed.class, fetch).reason();
    }

    // --- Success ---

    @Test
    void http200WithRecordsIsTheirCount() {
        FakeTransport http = new FakeTransport().answer("recallsByVehicle", 200, "recalls-civic-2024.json");

        assertEquals(new Fetch.Ok<>(3), client(http).recallCount("honda", "civic", 2024));
    }

    @Test
    void http200WithNoRecordsIsZero() {
        FakeTransport http = new FakeTransport().answer("recallsByVehicle", 200, "recalls-empty.json");

        assertEquals(new Fetch.Ok<>(0), client(http).recallCount("honda", "civic", 2024));
    }

    @Test
    void complaintsAreCountedByDistinctComplaintNumber() {
        // 4 records, but 11785347 appears twice
        FakeTransport http = new FakeTransport().answer("complaintsByVehicle", 200, "complaints-with-duplicate.json");

        assertEquals(new Fetch.Ok<>(3), client(http).complaintCount("honda", "civic sedan", 2024));
    }

    @Test
    void namesInTheComplaintIndexAreReturnedUpperCase() {
        FakeTransport http = new FakeTransport().answer("products/vehicle/models", 200, "complaint-index-honda-2024.json");

        assertEquals(new Fetch.Ok<>(Set.of("CIVIC SEDAN", "CIVIC HATCHBACK", "CR-V")),
                client(http).complaintModelNames("honda", 2024));
    }

    @Test
    void spacesInNamesAreSentAsPercent20() {
        FakeTransport http = new FakeTransport().answer("complaintsByVehicle", 200, "complaints-with-duplicate.json");

        client(http).complaintCount("honda", "civic sedan", 2024);

        assertTrue(http.requested.get(0).toString().contains("model=civic%20sedan"), http.requested.toString());
    }

    // --- Failures: never zero ---

    @Test
    void http400ThatSaysSuccessfullyIsAFailure() {
        // The live body for an unknown name, a missing vehicle, and a malformed request alike.
        FakeTransport http = new FakeTransport().answer("complaintsByVehicle", 400, "error-400.json");

        String reason = reason(client(http).complaintCount("honda", "civic", 2024));
        assertTrue(reason.startsWith("HTTP 400 {\"count\":0,\"message\":\"Results returned successfully\""), reason);
    }

    @Test
    void serverErrorIsAFailure() {
        FakeTransport http = new FakeTransport().answerBody("recallsByVehicle", 503, "<html>Service Unavailable</html>");

        assertTrue(reason(client(http).recallCount("honda", "civic", 2024)).startsWith("HTTP 503"));
    }

    @Test
    void timeoutIsAFailure() {
        FakeTransport http = new FakeTransport().fail("recallsByVehicle", new SocketTimeoutException("read timed out"));

        assertTrue(reason(client(http).recallCount("honda", "civic", 2024))
                .startsWith("request failed (SocketTimeoutException: read timed out)"));
    }

    @Test
    void unreadableBodyIsAFailure() {
        FakeTransport http = new FakeTransport().answerBody("recallsByVehicle", 200, "<html>maintenance</html>");

        assertTrue(reason(client(http).recallCount("honda", "civic", 2024)).startsWith("unreadable JSON"));
    }

    @Test
    void missingResultsListIsAFailure() {
        FakeTransport http = new FakeTransport().answerBody("recallsByVehicle", 200, "{\"Count\":3}");

        assertTrue(reason(client(http).recallCount("honda", "civic", 2024)).startsWith("no \"results\" list"));
    }

    @Test
    void countThatDisagreesWithTheRecordsIsAFailure() {
        // Says 135 but holds 2: possibly a partial (paged) response, so the number can't be trusted.
        FakeTransport http = new FakeTransport().answer("complaintsByVehicle", 200, "complaints-count-mismatch.json");

        assertTrue(reason(client(http).complaintCount("honda", "civic sedan", 2024))
                .startsWith("response says 135 records but contains 2"));
    }

    @Test
    void recordWithoutItsIdentifierIsAFailure() {
        FakeTransport http = new FakeTransport().answerBody("complaintsByVehicle", 200,
                "{\"count\":1,\"results\":[{\"crash\":false}]}");

        assertTrue(reason(client(http).complaintCount("honda", "civic sedan", 2024))
                .startsWith("a complaint without odiNumber"));
    }

    // --- Saved copies ---

    @Test
    void successfulResponseIsSavedAndReusedOnTheNextRun() throws Exception {
        FakeTransport first = new FakeTransport().answer("recallsByVehicle", 200, "recalls-civic-2024.json");
        new NhtsaClient(first, new RawResponseStore(tempDir, false)).recallCount("Honda", "CIVIC", 2024);

        assertTrue(Files.exists(tempDir.resolve("recalls").resolve("honda_civic_2024.json")));

        FakeTransport second = new FakeTransport();   // would throw on any request
        assertEquals(new Fetch.Ok<>(3),
                new NhtsaClient(second, new RawResponseStore(tempDir, false)).recallCount("Honda", "CIVIC", 2024));
        assertTrue(second.requested.isEmpty(), "the saved copy must be used");
    }

    @Test
    void failedResponseIsNotSavedSoItIsRetried() {
        FakeTransport http = new FakeTransport().answer("complaintsByVehicle", 400, "error-400.json");
        new NhtsaClient(http, new RawResponseStore(tempDir, false)).complaintCount("Honda", "CIVIC", 2024);

        assertTrue(!Files.exists(tempDir.resolve("complaints")), "a failure must not be cached");
    }

    @Test
    void refreshIgnoresSavedCopies() {
        FakeTransport first = new FakeTransport().answer("recallsByVehicle", 200, "recalls-civic-2024.json");
        new NhtsaClient(first, new RawResponseStore(tempDir, false)).recallCount("Honda", "CIVIC", 2024);

        FakeTransport again = new FakeTransport().answer("recallsByVehicle", 200, "recalls-empty.json");
        assertEquals(new Fetch.Ok<>(0),
                new NhtsaClient(again, new RawResponseStore(tempDir, true)).recallCount("Honda", "CIVIC", 2024));
        assertEquals(1, again.requested.size());
    }
}
