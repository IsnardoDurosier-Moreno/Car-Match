package com.dealership.repository;

import java.time.Instant;
import java.util.UUID;

/** One line of a user's list of profiles; {@link ProfileRepository#find} gives the whole profile. */
public record ProfileSummary(UUID publicId, String name, int version, Instant updatedAt) {
}
