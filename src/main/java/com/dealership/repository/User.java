package com.dealership.repository;

import java.time.Instant;
import java.util.UUID;

/**
 * A person who can sign in, as the rest of the app sees them: the public id, never the internal one, and never the
 * password hash (so it can't end up in a log or a response by accident; login reads it on its own, item 7).
 */
public record User(UUID publicId, String email, String displayName, Instant createdAt) {
}
