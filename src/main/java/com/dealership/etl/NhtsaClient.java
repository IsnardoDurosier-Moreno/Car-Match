package com.dealership.etl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * NHTSA's recalls and complaints APIs (DATA_SOURCES.md), with the rules learned from live calls:
 * <ul>
 *   <li><b>Only HTTP 200 is success.</b> NHTSA answers an unknown model name, a vehicle that doesn't exist, and a
 *       malformed request alike with HTTP 400 and the message "Results returned successfully"; that is a failure,
 *       never "zero".</li>
 *   <li>A 200 response must contain a results list whose length matches its count, or it is treated as unreliable.</li>
 *   <li>Complaints are counted by distinct complaint number ({@code odiNumber}).</li>
 *   <li>The recalls and complaints endpoints accept different model names, so each is called with its own.</li>
 * </ul>
 */
public class NhtsaClient {

    static final String BASE = "https://api.nhtsa.gov";
    private static final int MAX_BODY_IN_REPORT = 120;

    private final HttpTransport http;
    private final RawResponseStore store;
    private final ObjectMapper json = new ObjectMapper();

    public NhtsaClient(HttpTransport http, RawResponseStore store) {
        this.http = http;
        this.store = store;
    }

    /**
     * NHTSA's model names for a make and year in its complaint index, e.g. "CIVIC SEDAN". A complaints request is
     * only made for a name in this list; an unlisted name is a mapping problem to fix, not a vehicle with no complaints.
     */
    public Fetch<Set<String>> complaintModelNames(String make, int year) {
        URI uri = uri("/products/vehicle/models?modelYear=" + year + "&make=" + enc(make) + "&issueType=c");
        Fetch<JsonNode> results = results("complaint-index", make + " " + year, uri, "results", "count");
        if (results instanceof Fetch.Failed<JsonNode> failed) {
            return new Fetch.Failed<>(failed.reason());
        }
        Set<String> names = new HashSet<>();
        for (JsonNode row : ((Fetch.Ok<JsonNode>) results).value()) {
            names.add(row.path("model").asText().toUpperCase(Locale.ROOT));
        }
        return new Fetch.Ok<>(names);
    }

    /** Number of recall campaigns for this NHTSA recalls-model name, make, and year. */
    public Fetch<Integer> recallCount(String make, String model, int year) {
        URI uri = uri("/recalls/recallsByVehicle?make=" + enc(make) + "&model=" + enc(model) + "&modelYear=" + year);
        Fetch<JsonNode> results = results("recalls", make + " " + model + " " + year, uri, "results", "Count");
        if (results instanceof Fetch.Failed<JsonNode> failed) {
            return new Fetch.Failed<>(failed.reason());
        }
        Set<String> campaigns = new HashSet<>();
        for (JsonNode recall : ((Fetch.Ok<JsonNode>) results).value()) {
            String campaign = recall.path("NHTSACampaignNumber").asText("");
            if (campaign.isEmpty()) {
                return new Fetch.Failed<>("a recall without NHTSACampaignNumber: " + uri);
            }
            campaigns.add(campaign);
        }
        return new Fetch.Ok<>(campaigns.size());
    }

    /** Number of distinct complaints for this NHTSA complaints-model name, make, and year. */
    public Fetch<Integer> complaintCount(String make, String model, int year) {
        URI uri = uri("/complaints/complaintsByVehicle?make=" + enc(make) + "&model=" + enc(model) + "&modelYear=" + year);
        Fetch<JsonNode> results = results("complaints", make + " " + model + " " + year, uri, "results", "count");
        if (results instanceof Fetch.Failed<JsonNode> failed) {
            return new Fetch.Failed<>(failed.reason());
        }
        Set<Long> complaints = new HashSet<>();
        for (JsonNode complaint : ((Fetch.Ok<JsonNode>) results).value()) {
            if (!complaint.path("odiNumber").canConvertToLong()) {
                return new Fetch.Failed<>("a complaint without odiNumber: " + uri);
            }
            complaints.add(complaint.path("odiNumber").asLong());
        }
        return new Fetch.Ok<>(complaints.size());
    }

    /**
     * GETs the URI (or reads the saved copy) and returns its results array, applying the success rules.
     *
     * @param countField NHTSA spells it "Count" on some endpoints and "count" on others
     */
    private Fetch<JsonNode> results(String kind, String key, URI uri, String resultsField, String countField) {
        String body = store == null ? null : store.read(kind, key).orElse(null);
        boolean fromStore = body != null;
        if (!fromStore) {
            HttpTransport.Reply reply;
            try {
                reply = http.get(uri);
            } catch (IOException e) {
                return new Fetch.Failed<>("request failed (" + e.getClass().getSimpleName() + ": " + e.getMessage()
                        + "): " + uri);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new Fetch.Failed<>("interrupted: " + uri);
            }
            if (reply.status() != 200) {
                return new Fetch.Failed<>("HTTP " + reply.status() + " " + excerpt(reply.body()) + ": " + uri);
            }
            body = reply.body();
        }

        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (IOException e) {
            return new Fetch.Failed<>("unreadable JSON: " + uri);
        }
        JsonNode results = root == null ? null : root.get(resultsField);
        if (results == null || !results.isArray()) {
            return new Fetch.Failed<>("no \"" + resultsField + "\" list in the response: " + uri);
        }
        JsonNode count = root.get(countField);
        if (count != null && count.canConvertToInt() && count.asInt() != results.size()) {
            return new Fetch.Failed<>("response says " + count.asInt() + " records but contains " + results.size()
                    + " (partial response?): " + uri);
        }
        if (!fromStore && store != null) {
            store.write(kind, key, body);
        }
        return new Fetch.Ok<>(results);
    }

    private static URI uri(String pathAndQuery) {
        return URI.create(BASE + pathAndQuery);
    }

    /** URL-encodes a query value; spaces as %20, which NHTSA accepts ("civic%20sedan"). */
    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String excerpt(String body) {
        if (body == null) {
            return "(no body)";
        }
        String oneLine = body.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= MAX_BODY_IN_REPORT ? oneLine : oneLine.substring(0, MAX_BODY_IN_REPORT) + "...";
    }
}
