package com.dealership.repository;

import com.dealership.preference.UserPreferences;

import java.time.Instant;
import java.util.UUID;

/**
 * A saved preference profile: its public id, its name, its version (optimistic locking, item 4) and times, and the
 * request itself as the engine's {@link UserPreferences}.
 */
public record StoredProfile(UUID publicId, String name, int version, Instant createdAt, Instant updatedAt,
                            UserPreferences preferences) {
}
