package com.dealership.etl;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Answers requests from saved sample responses (src/test/resources/nhtsa); records every URI asked for. */
class FakeTransport implements HttpTransport {

    private static final Path FIXTURES = Path.of("src/test/resources/nhtsa");

    private final Map<String, Object> answers = new LinkedHashMap<>();   // URI substring -> Reply or IOException
    final List<URI> requested = new ArrayList<>();

    /** Requests whose URI contains {@code uriPart} get this status and the body of {@code fixture}. */
    FakeTransport answer(String uriPart, int status, String fixture) {
        answers.put(uriPart, new Reply(status, read(fixture)));
        return this;
    }

    FakeTransport answerBody(String uriPart, int status, String body) {
        answers.put(uriPart, new Reply(status, body));
        return this;
    }

    FakeTransport fail(String uriPart, IOException e) {
        answers.put(uriPart, e);
        return this;
    }

    @Override
    public Reply get(URI uri) throws IOException {
        requested.add(uri);
        for (Map.Entry<String, Object> entry : answers.entrySet()) {
            if (uri.toString().contains(entry.getKey())) {
                if (entry.getValue() instanceof IOException e) {
                    throw e;
                }
                return (Reply) entry.getValue();
            }
        }
        throw new AssertionError("Unexpected request: " + uri);
    }

    static String read(String fixture) {
        try {
            return Files.readString(FIXTURES.resolve(fixture), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
