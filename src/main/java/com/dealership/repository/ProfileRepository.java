package com.dealership.repository;

import com.dealership.model.BodyStyle;
import com.dealership.model.Drivetrain;
import com.dealership.model.Transmission;
import com.dealership.model.VehicleCondition;
import com.dealership.preference.Criterion;
import com.dealership.preference.InvalidPreferencesException;
import com.dealership.preference.UserPreferences;
import com.dealership.preference.VehicleUseCase;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Preference profiles (V8), with plain JDBC: a user's saved requests, each stored as the engine's
 * {@link UserPreferences} (owner, 2027-01-02). One {@code preference_profiles} row holds the single values; the sets
 * and the importance ratings are child rows in five {@code profile_*} tables.
 * <p>
 * <b>Saving is several statements</b> (the row, then its child rows), so it must run inside one transaction, or a
 * failure halfway would leave a profile with only some of its children. Every method works on the connection it is
 * given and never commits: the caller wraps it in {@link Transactions#inTransaction}, which keeps all of it or none.
 * <p>
 * <b>Only the owner's profiles:</b> every method names the user and matches {@code user_id} in its SQL, so another
 * user's profile is simply not found.
 * <p>
 * <b>Reading builds the preferences through {@link UserPreferences#builder()}</b>, so the core's rules check a
 * stored profile again; a row they refuse (written around the app, say through psql) is reported, never repaired.
 * <p>
 * The version number (optimistic locking) is raised by every update; refusing a stale save is item 4.
 */
public class ProfileRepository {

    /** The single values, in the order {@link #bindValues} binds them. */
    private static final List<String> VALUE_COLUMNS = List.of(
            "name", "budget_max", "required_budget_min", "preferred_budget_min", "min_passengers", "condition",
            "required_min_mpg", "preferred_min_mpg", "required_min_horsepower", "required_max_horsepower",
            "preferred_min_horsepower", "preferred_max_horsepower", "primary_use_case");

    private static final String INSERT = "INSERT INTO preference_profiles (" + String.join(", ", VALUE_COLUMNS)
            + ", user_id) VALUES (" + "?, ".repeat(VALUE_COLUMNS.size()) + "?) "
            + "RETURNING id, public_id, version, created_at, updated_at";

    private static final String UPDATE = "UPDATE preference_profiles SET "
            + String.join(" = ?, ", VALUE_COLUMNS) + " = ?, version = version + 1 "
            + "WHERE public_id = ? AND user_id = ? "
            + "RETURNING id, public_id, version, created_at, updated_at";

    private static final String SELECT = "SELECT id, public_id, version, created_at, updated_at, "
            + String.join(", ", VALUE_COLUMNS) + " FROM preference_profiles WHERE public_id = ? AND user_id = ?";

    /** The child tables, in the order they are written. Deleting a profile's children goes through all of them. */
    private static final List<String> CHILD_TABLES = List.of("profile_vehicle_types", "profile_drivetrains",
            "profile_transmissions", "profile_secondary_use_cases", "profile_importance");

    /**
     * Stores a new profile for the user: the row, then its child rows.
     *
     * @return the stored profile, version 1
     * @throws UnknownUserException      if no user has this public id
     * @throws ProfileNameTakenException if the user has a profile with this name, ignoring case
     */
    public StoredProfile create(Connection conn, UUID user, String name, UserPreferences preferences)
            throws SQLException {
        int userId = UserRepository.requireInternalId(conn, user);
        try (PreparedStatement ps = conn.prepareStatement(INSERT)) {
            int next = bindValues(ps, name, preferences);
            ps.setInt(next, userId);
            return writeChildren(conn, ps, name, preferences).orElseThrow();
        }
    }

    /**
     * Replaces one of the user's profiles: the row's values and name, then all of its child rows (the old ones are
     * deleted, the new ones inserted). The version goes up by 1.
     *
     * @return the stored profile, or empty if the user has no profile with this id (nothing was changed)
     * @throws ProfileNameTakenException if the user has another profile with the new name, ignoring case
     */
    public Optional<StoredProfile> update(Connection conn, UUID user, UUID profile, String name,
                                          UserPreferences preferences) throws SQLException {
        Optional<Integer> userId = UserRepository.internalId(conn, user);
        if (userId.isEmpty()) {
            return Optional.empty();
        }
        try (PreparedStatement ps = conn.prepareStatement(UPDATE)) {
            int next = bindValues(ps, name, preferences);
            ps.setObject(next, profile);
            ps.setInt(next + 1, userId.get());
            return writeChildren(conn, ps, name, preferences);
        }
    }

    /** One of the user's profiles, whole; empty if the user has no profile with this id. */
    public Optional<StoredProfile> find(Connection conn, UUID user, UUID profile) throws SQLException {
        Optional<Integer> userId = UserRepository.internalId(conn, user);
        if (userId.isEmpty()) {
            return Optional.empty();
        }
        try (PreparedStatement ps = conn.prepareStatement(SELECT)) {
            ps.setObject(1, profile);
            ps.setInt(2, userId.get());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(read(conn, rs)) : Optional.empty();
            }
        }
    }

    /** The user's profiles, by name (ignoring case); empty for a user with none, or no such user. */
    public List<ProfileSummary> list(Connection conn, UUID user) throws SQLException {
        String sql = """
                SELECT p.public_id, p.name, p.version, p.updated_at
                FROM preference_profiles p
                JOIN users u ON u.id = p.user_id
                WHERE u.public_id = ?
                ORDER BY lower(p.name)
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, user);
            try (ResultSet rs = ps.executeQuery()) {
                List<ProfileSummary> profiles = new ArrayList<>();
                while (rs.next()) {
                    profiles.add(new ProfileSummary(rs.getObject("public_id", UUID.class), rs.getString("name"),
                            rs.getInt("version"), instant(rs, "updated_at")));
                }
                return profiles;
            }
        }
    }

    /**
     * Deletes one of the user's profiles; its child rows go with it (V8: ON DELETE CASCADE).
     *
     * @return false if the user has no profile with this id (nothing was deleted)
     */
    public boolean delete(Connection conn, UUID user, UUID profile) throws SQLException {
        String sql = "DELETE FROM preference_profiles WHERE public_id = ? "
                + "AND user_id = (SELECT id FROM users WHERE public_id = ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, profile);
            ps.setObject(2, user);
            return ps.executeUpdate() == 1;
        }
    }

    // --- writing ---

    /** Binds the name and the single values from parameter 1 on; returns the next parameter's index. */
    private static int bindValues(PreparedStatement ps, String name, UserPreferences p) throws SQLException {
        int i = 1;
        ps.setString(i++, name);
        ps.setBigDecimal(i++, p.getBudgetMax());
        ps.setObject(i++, p.getRequiredBudgetMin(), Types.NUMERIC);
        ps.setObject(i++, p.getPreferredBudgetMin(), Types.NUMERIC);
        ps.setInt(i++, p.getMinPassengers());
        ps.setString(i++, p.getCondition().name());
        ps.setObject(i++, p.getRequiredMinMpg(), Types.INTEGER);
        ps.setObject(i++, p.getPreferredMinMpg(), Types.INTEGER);
        ps.setObject(i++, p.getRequiredMinHorsepower(), Types.INTEGER);
        ps.setObject(i++, p.getRequiredMaxHorsepower(), Types.INTEGER);
        ps.setObject(i++, p.getPreferredMinHorsepower(), Types.INTEGER);
        ps.setObject(i++, p.getPreferredMaxHorsepower(), Types.INTEGER);
        ps.setString(i++, p.getPrimaryUseCase().name());
        return i;
    }

    /**
     * Runs the row's INSERT or UPDATE (which returns the row), then replaces the child rows. Empty if no row
     * matched (an update of a profile that isn't the user's).
     */
    private static Optional<StoredProfile> writeChildren(Connection conn, PreparedStatement rowStatement,
                                                         String name, UserPreferences preferences)
            throws SQLException {
        int profileId;
        StoredProfile stored;
        try (ResultSet rs = rowStatement.executeQuery()) {
            if (!rs.next()) {
                return Optional.empty();
            }
            profileId = rs.getInt("id");
            stored = new StoredProfile(rs.getObject("public_id", UUID.class), name, rs.getInt("version"),
                    instant(rs, "created_at"), instant(rs, "updated_at"), preferences);
        } catch (SQLException e) {
            if (PostgresErrors.isUniqueViolation(e, "preference_profiles_name_unique")) {
                throw new ProfileNameTakenException(name, e);
            }
            throw e;
        }
        deleteChildren(conn, profileId);
        insertChildren(conn, profileId, preferences);
        return Optional.of(stored);
    }

    private static void deleteChildren(Connection conn, int profileId) throws SQLException {
        for (String table : CHILD_TABLES) {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM " + table + " WHERE profile_id = ?")) {
                ps.setInt(1, profileId);
                ps.executeUpdate();
            }
        }
    }

    /** No rows for an empty set: "no choice made" (V8). */
    private static void insertChildren(Connection conn, int profileId, UserPreferences p) throws SQLException {
        insertValues(conn, "INSERT INTO profile_vehicle_types (profile_id, body_style) VALUES (?, ?)",
                profileId, p.getVehicleTypes());
        insertValues(conn, "INSERT INTO profile_drivetrains (profile_id, kind, drivetrain) VALUES (?, 'REQUIRED', ?)",
                profileId, p.getRequiredDrivetrains());
        insertValues(conn, "INSERT INTO profile_drivetrains (profile_id, kind, drivetrain) VALUES (?, 'PREFERRED', ?)",
                profileId, p.getPreferredDrivetrains());
        insertValues(conn,
                "INSERT INTO profile_transmissions (profile_id, kind, transmission) VALUES (?, 'REQUIRED', ?)",
                profileId, p.getRequiredTransmissions());
        insertValues(conn,
                "INSERT INTO profile_transmissions (profile_id, kind, transmission) VALUES (?, 'PREFERRED', ?)",
                profileId, p.getPreferredTransmissions());
        insertValues(conn, "INSERT INTO profile_secondary_use_cases (profile_id, use_case) VALUES (?, ?)",
                profileId, p.getSecondaryUseCases());

        Map<Criterion, Integer> ratings = p.getImportance();
        if (!ratings.isEmpty()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO profile_importance (profile_id, criterion, rating) VALUES (?, ?, ?)")) {
                for (Map.Entry<Criterion, Integer> rating : ratings.entrySet()) {
                    ps.setInt(1, profileId);
                    ps.setString(2, rating.getKey().name());
                    ps.setInt(3, rating.getValue());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        }
    }

    /** One batch: all rows in one round trip to the server, still inside the caller's transaction. */
    private static void insertValues(Connection conn, String sql, int profileId, Collection<? extends Enum<?>> values)
            throws SQLException {
        if (values.isEmpty()) {
            return;
        }
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (Enum<?> value : values) {
                ps.setInt(1, profileId);
                ps.setString(2, value.name());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    // --- reading ---

    private static StoredProfile read(Connection conn, ResultSet rs) throws SQLException {
        int profileId = rs.getInt("id");
        UUID publicId = rs.getObject("public_id", UUID.class);
        UserPreferences.Builder b = UserPreferences.builder()
                .budgetMax(rs.getBigDecimal("budget_max"))
                .requiredBudgetMin(rs.getObject("required_budget_min", BigDecimal.class))
                .preferredBudgetMin(rs.getObject("preferred_budget_min", BigDecimal.class))
                .minPassengers(rs.getInt("min_passengers"))
                .condition(VehicleCondition.valueOf(rs.getString("condition")))
                .requiredMinMpg(rs.getObject("required_min_mpg", Integer.class))
                .preferredMinMpg(rs.getObject("preferred_min_mpg", Integer.class))
                .requiredMinHorsepower(rs.getObject("required_min_horsepower", Integer.class))
                .requiredMaxHorsepower(rs.getObject("required_max_horsepower", Integer.class))
                .preferredMinHorsepower(rs.getObject("preferred_min_horsepower", Integer.class))
                .preferredMaxHorsepower(rs.getObject("preferred_max_horsepower", Integer.class))
                .primaryUseCase(VehicleUseCase.valueOf(rs.getString("primary_use_case")))
                .vehicleTypes(readSet(conn, "SELECT body_style FROM profile_vehicle_types WHERE profile_id = ?",
                        profileId, BodyStyle.class))
                .requiredDrivetrains(readSet(conn, "SELECT drivetrain FROM profile_drivetrains "
                        + "WHERE profile_id = ? AND kind = 'REQUIRED'", profileId, Drivetrain.class))
                .preferredDrivetrains(readSet(conn, "SELECT drivetrain FROM profile_drivetrains "
                        + "WHERE profile_id = ? AND kind = 'PREFERRED'", profileId, Drivetrain.class))
                .requiredTransmissions(readSet(conn, "SELECT transmission FROM profile_transmissions "
                        + "WHERE profile_id = ? AND kind = 'REQUIRED'", profileId, Transmission.class))
                .preferredTransmissions(readSet(conn, "SELECT transmission FROM profile_transmissions "
                        + "WHERE profile_id = ? AND kind = 'PREFERRED'", profileId, Transmission.class))
                .secondaryUseCases(readSet(conn,
                        "SELECT use_case FROM profile_secondary_use_cases WHERE profile_id = ?",
                        profileId, VehicleUseCase.class));
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT criterion, rating FROM profile_importance WHERE profile_id = ?")) {
            ps.setInt(1, profileId);
            try (ResultSet ratings = ps.executeQuery()) {
                while (ratings.next()) {
                    b.importance(Criterion.valueOf(ratings.getString("criterion")), ratings.getInt("rating"));
                }
            }
        }

        UserPreferences preferences;
        try {
            preferences = b.build();
        } catch (InvalidPreferencesException e) {
            // Stored, but not a valid request: a data problem to fix, not something to repair silently.
            throw new RepositoryException("Stored profile " + publicId + " breaks the core's rules: "
                    + e.getMessage(), e);
        }
        return new StoredProfile(publicId, rs.getString("name"), rs.getInt("version"), instant(rs, "created_at"),
                instant(rs, "updated_at"), preferences);
    }

    private static <E extends Enum<E>> Set<E> readSet(Connection conn, String sql, int profileId, Class<E> type)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, profileId);
            try (ResultSet rs = ps.executeQuery()) {
                Set<E> values = EnumSet.noneOf(type);
                while (rs.next()) {
                    values.add(Enum.valueOf(type, rs.getString(1)));
                }
                return values;
            }
        }
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }
}
