package com.dealership.repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Users (V8 {@code users}), with plain JDBC. Every method works on the connection it is given and never commits:
 * the caller's transaction decides ({@link Transactions}; ARCHITECTURE.md, transactions walkthrough, section 7).
 * Users are named by their public id; the internal id stays inside SQL.
 * <p>
 * Deleting a user is Stage 7 item 6; reading the password hash for login is item 7.
 */
public class UserRepository {

    private static final String COLUMNS = "public_id, email, display_name, created_at";

    /**
     * Stores a new user. The database checks the email's format, the display name and that the hash is in BCrypt
     * format (V8); hashing the password is not done here (item 7).
     *
     * @param passwordHash a BCrypt hash, never the password
     * @throws EmailAlreadyUsedException if another user has this address, ignoring case (after this refusal the
     *                                   transaction can't go on: PostgreSQL has aborted it)
     */
    public User create(Connection conn, String email, String displayName, String passwordHash) throws SQLException {
        String sql = "INSERT INTO users (email, display_name, password_hash) VALUES (?, ?, ?) RETURNING " + COLUMNS;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, email);
            ps.setString(2, displayName);
            ps.setString(3, passwordHash);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return user(rs);
            }
        } catch (SQLException e) {
            if (PostgresErrors.isUniqueViolation(e, "users_email_unique")) {
                throw new EmailAlreadyUsedException(e);
            }
            throw e;
        }
    }

    public Optional<User> findByPublicId(Connection conn, UUID publicId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT " + COLUMNS + " FROM users WHERE public_id = ?")) {
            ps.setObject(1, publicId);
            return one(ps);
        }
    }

    /** Ignoring case, as the database compares addresses ({@code lower(email)}, which uses the unique index). */
    public Optional<User> findByEmail(Connection conn, String email) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT " + COLUMNS + " FROM users WHERE lower(email) = lower(?)")) {
            ps.setString(1, email);
            return one(ps);
        }
    }

    /** The internal id of a user, for the other repositories' statements; empty if no user has this public id. */
    static Optional<Integer> internalId(Connection conn, UUID publicId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT id FROM users WHERE public_id = ?")) {
            ps.setObject(1, publicId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(rs.getInt(1)) : Optional.empty();
            }
        }
    }

    /** As {@link #internalId}, for storing something: an unknown user is refused. */
    static int requireInternalId(Connection conn, UUID publicId) throws SQLException {
        return internalId(conn, publicId).orElseThrow(() -> new UnknownUserException(publicId));
    }

    private static Optional<User> one(PreparedStatement ps) throws SQLException {
        try (ResultSet rs = ps.executeQuery()) {
            return rs.next() ? Optional.of(user(rs)) : Optional.empty();
        }
    }

    private static User user(ResultSet rs) throws SQLException {
        return new User(rs.getObject("public_id", UUID.class), rs.getString("email"), rs.getString("display_name"),
                rs.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
