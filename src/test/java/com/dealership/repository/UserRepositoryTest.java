package com.dealership.repository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.UUID;

import static com.dealership.repository.UserDataFixtures.HASH;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * {@link UserRepository}. Each test runs in one transaction that is rolled back at the end: the repository works on
 * the connection it is given, so the test simply gives it its own. Made-up people only.
 */
class UserRepositoryTest {

    private static final String NAME = "car_dealership_user_repository_test";
    private static DataSource db;
    private final UserRepository users = new UserRepository();
    private Connection c;

    @BeforeAll
    static void createDatabase() throws Exception {
        String skip = TestDatabase.skipReason();
        assumeTrue(skip == null, () -> skip);
        db = TestDatabase.freshDatabase(NAME);
    }

    @BeforeEach
    void begin() throws SQLException {
        c = db.getConnection();
        c.setAutoCommit(false);
    }

    @AfterEach
    void rollBack() throws SQLException {
        c.rollback();
        c.close();
    }

    @Test
    void aNewUserComesBackWithAPublicIdTheEmailAsTypedAndACreationTime() throws Exception {
        User ann = users.create(c, "Ann@Example.com", "Ann", HASH);
        assertNotNull(ann.publicId());
        assertEquals("Ann@Example.com", ann.email());
        assertEquals("Ann", ann.displayName());
        assertNotNull(ann.createdAt());
        assertEquals(ann, users.findByPublicId(c, ann.publicId()).orElseThrow());
    }

    @Test
    void aUserIsFoundByEmailIgnoringCase() throws Exception {
        User ann = users.create(c, "Ann@Example.com", "Ann", HASH);
        assertEquals(ann, users.findByEmail(c, "ann@example.com").orElseThrow());
        assertEquals(ann, users.findByEmail(c, "ANN@EXAMPLE.COM").orElseThrow());
        assertTrue(users.findByEmail(c, "bob@example.com").isEmpty());
    }

    @Test
    void anUnknownPublicIdFindsNobody() throws Exception {
        users.create(c, "ann@example.com", "Ann", HASH);
        assertTrue(users.findByPublicId(c, UUID.randomUUID()).isEmpty());
    }

    @Test
    void anEmailAlreadyUsedIgnoringCaseIsRefusedWithoutRepeatingTheAddress() throws Exception {
        users.create(c, "Ann@Example.com", "Ann", HASH);
        Savepoint before = c.setSavepoint();
        EmailAlreadyUsedException e = assertThrows(EmailAlreadyUsedException.class,
                () -> users.create(c, "ann@EXAMPLE.com", "Another Ann", HASH));
        c.rollback(before);
        assertFalse(e.getMessage().toLowerCase().contains("ann@example.com"), e.getMessage());
        assertEquals("Ann", users.findByEmail(c, "ann@example.com").orElseThrow().displayName());
    }

    @Test
    void aValueTheDatabaseRefusesForAnotherReasonStaysAnSqlError() throws Exception {
        // Not in BCrypt format: refused by a CHECK (23514), not mistaken for a duplicate email.
        SQLException e = assertThrows(SQLException.class, () -> users.create(c, "ann@example.com", "Ann", "secret"));
        assertEquals("23514", e.getSQLState());
    }
}
