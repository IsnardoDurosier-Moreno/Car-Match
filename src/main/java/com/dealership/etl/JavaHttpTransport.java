package com.dealership.etl;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * The real network, through Java's built-in HTTP client. Waits {@code pause} between requests, because NHTSA
 * controls traffic with "an automated traffic rate control mechanism" (DATA_SOURCES.md).
 */
public class JavaHttpTransport implements HttpTransport {

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    private final Duration pause;
    private long lastRequestAt;

    public JavaHttpTransport(Duration pause) {
        this.pause = pause;
    }

    @Override
    public synchronized Reply get(URI uri) throws IOException, InterruptedException {
        long wait = lastRequestAt + pause.toMillis() - System.currentTimeMillis();
        if (wait > 0) {
            Thread.sleep(wait);
        }
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("Accept", "application/json")
                .header("User-Agent", "CarMatch-importer")
                .GET()
                .build();
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Reply(response.statusCode(), response.body());
        } finally {
            lastRequestAt = System.currentTimeMillis();
        }
    }
}
