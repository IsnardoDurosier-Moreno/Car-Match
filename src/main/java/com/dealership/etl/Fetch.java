package com.dealership.etl;

/**
 * The outcome of asking a source for something: either the value, or why it couldn't be had.
 * A failure is never turned into a default value (such as zero) by the code that receives it.
 */
public sealed interface Fetch<T> {

    record Ok<T>(T value) implements Fetch<T> {}

    /** @param reason what went wrong, for the import report (status, body excerpt, or exception message) */
    record Failed<T>(String reason) implements Fetch<T> {}
}
