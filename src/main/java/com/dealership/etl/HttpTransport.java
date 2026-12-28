package com.dealership.etl;

import java.io.IOException;
import java.net.URI;

/**
 * Sends one GET request. An interface so tests can answer from saved sample responses instead of the network.
 */
public interface HttpTransport {

    /** The status code and body as received; transport problems (timeout, no connection) throw IOException. */
    record Reply(int status, String body) {}

    Reply get(URI uri) throws IOException, InterruptedException;
}
