package com.dealership.repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The cars a user saved (V8 {@code saved_vehicles}), with plain JDBC. A car is named by its public id (e.g. "c001",
 * a catalogue configuration), as everywhere else; every method names the user and only touches that user's rows.
 * Works on the connection it is given and never commits ({@link Transactions}).
 * <p>
 * Any catalogue configuration can be saved here. Reporting a saved car that policy hides or the catalogue no longer
 * offers is the service's job (item 5).
 */
public class SavedVehicleRepository {

    /**
     * Saves a car for the user. Saving it again changes nothing (the first saved time is kept) and is reported as
     * {@link SaveResult#ALREADY_SAVED} (owner, 2027-01-02).
     *
     * @throws UnknownUserException if no user has this public id
     * @throws UnknownCarException  if no configuration has this public id
     */
    public SaveResult save(Connection conn, UUID user, String carId) throws SQLException {
        int userId = UserRepository.requireInternalId(conn, user);
        int configurationId = configurationId(conn, carId);
        // ON CONFLICT DO NOTHING rather than "look first, then insert": two saves at the same moment can't both
        // insert, and neither fails; the second one simply changes nothing.
        String sql = "INSERT INTO saved_vehicles (user_id, configuration_id) VALUES (?, ?) ON CONFLICT DO NOTHING";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            ps.setInt(2, configurationId);
            return ps.executeUpdate() == 1 ? SaveResult.SAVED : SaveResult.ALREADY_SAVED;
        }
    }

    /** The user's saved cars, oldest first; empty for a user with none, or no such user. */
    public List<SavedVehicle> list(Connection conn, UUID user) throws SQLException {
        String sql = """
                SELECT c.public_id, s.saved_at
                FROM saved_vehicles s
                JOIN users u ON u.id = s.user_id
                JOIN configurations c ON c.id = s.configuration_id
                WHERE u.public_id = ?
                ORDER BY s.saved_at, c.public_id
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, user);
            try (ResultSet rs = ps.executeQuery()) {
                List<SavedVehicle> saved = new ArrayList<>();
                while (rs.next()) {
                    saved.add(new SavedVehicle(rs.getString("public_id"),
                            rs.getObject("saved_at", OffsetDateTime.class).toInstant()));
                }
                return saved;
            }
        }
    }

    /** @return false if the user hadn't saved this car (nothing was removed) */
    public boolean remove(Connection conn, UUID user, String carId) throws SQLException {
        String sql = """
                DELETE FROM saved_vehicles
                WHERE user_id = (SELECT id FROM users WHERE public_id = ?)
                  AND configuration_id = (SELECT id FROM configurations WHERE public_id = ?)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, user);
            ps.setString(2, carId);
            return ps.executeUpdate() == 1;
        }
    }

    private static int configurationId(Connection conn, String carId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT id FROM configurations WHERE public_id = ?")) {
            ps.setString(1, carId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new UnknownCarException(carId);
                }
                return rs.getInt(1);
            }
        }
    }
}
