package com.dealership.repository;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Stage 7 item 1: how PostgreSQL transactions behave, shown with two (or three) connections to one throwaway
 * {@code _test} database. Each test is one claim of ARCHITECTURE.md's "Transactions walkthrough"; the app's own code
 * is not involved. The table {@code demo} stands in for a preference profile: a budget and a version.
 */
class TransactionBehaviourTest {

    private static final String NAME = "car_dealership_tx_test";

    private DataSource db;
    private final List<Connection> open = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        String skip = TestDatabase.skipReason();
        assumeTrue(skip == null, () -> skip);
        db = TestDatabase.emptyDatabase(NAME);
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            s.execute("CREATE TABLE demo (id INTEGER PRIMARY KEY, budget INTEGER NOT NULL, "
                    + "version INTEGER NOT NULL DEFAULT 1)");
            s.execute("INSERT INTO demo (id, budget) VALUES (1, 100), (2, 200)");
        }
    }

    @AfterEach
    void closeConnections() throws SQLException {
        for (Connection c : open) {
            c.close();      // closing an open transaction rolls it back
        }
    }

    /** A new connection; {@code inTransaction} turns autocommit off, so statements wait for commit() or rollback(). */
    private Connection connect(boolean inTransaction) throws SQLException {
        Connection c = db.getConnection();
        open.add(c);
        c.setAutoCommit(!inTransaction);
        return c;
    }

    private static void execute(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    private static int update(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement()) {
            return s.executeUpdate(sql);
        }
    }

    private static int number(Connection c, String sql) throws SQLException {
        try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static int budget(Connection c, int id) throws SQLException {
        return number(c, "SELECT budget FROM demo WHERE id = " + id);
    }

    private static String refusal(Executable action) {
        SQLException e = assertThrows(SQLException.class, action::run);
        return e.getSQLState();
    }

    @FunctionalInterface
    private interface Executable {
        void run() throws SQLException;
    }

    // --- 1. All or nothing, invisible until commit ---

    @Test
    void uncommittedWorkIsInvisibleToOthersAndRollbackUndoesIt() throws Exception {
        Connection writer = connect(true);
        Connection reader = connect(false);

        execute(writer, "INSERT INTO demo (id, budget) VALUES (3, 300)");
        assertEquals(3, number(writer, "SELECT count(*) FROM demo"), "the writer sees its own work");
        assertEquals(2, number(reader, "SELECT count(*) FROM demo"), "nobody else does (no dirty reads)");

        writer.rollback();
        assertEquals(2, number(writer, "SELECT count(*) FROM demo"), "rollback undid it");
    }

    @Test
    void committedWorkBecomesVisibleToEveryone() throws Exception {
        Connection writer = connect(true);
        Connection reader = connect(false);

        execute(writer, "INSERT INTO demo (id, budget) VALUES (3, 300)");
        execute(writer, "UPDATE demo SET budget = 150 WHERE id = 1");
        writer.commit();

        assertEquals(3, number(reader, "SELECT count(*) FROM demo"));
        assertEquals(150, budget(reader, 1), "both statements arrived together");
    }

    @Test
    void withAutocommitEachStatementIsItsOwnTransaction() throws Exception {
        Connection writer = connect(false);   // the JDBC default
        Connection reader = connect(false);

        execute(writer, "INSERT INTO demo (id, budget) VALUES (3, 300)");
        assertEquals(3, number(reader, "SELECT count(*) FROM demo"), "visible at once");

        // Nothing is left to undo: the driver refuses rollback() in autocommit mode.
        SQLException e = assertThrows(SQLException.class, writer::rollback);
        assertTrue(e.getMessage().toLowerCase().contains("autocommit"), e.getMessage());
    }

    @Test
    void thePoolRollsBackAndResetsAConnectionHandedBackMidTransaction() throws Exception {
        // The app and the commands use a Hikari pool: close() hands the connection back instead of closing it.
        HikariConfig config = new HikariConfig();
        config.setDataSource(db);
        config.setMaximumPoolSize(1);                       // so the second borrow gets the same connection
        try (HikariDataSource pool = new HikariDataSource(config)) {
            try (Connection first = pool.getConnection()) {
                first.setAutoCommit(false);
                execute(first, "INSERT INTO demo (id, budget) VALUES (3, 300)");
            }                                               // handed back without commit() or rollback()
            try (Connection second = pool.getConnection()) {
                assertTrue(second.getAutoCommit(), "autocommit is back on for the next borrower");
                assertEquals(2, number(second, "SELECT count(*) FROM demo"), "the unfinished insert was rolled back");
            }
        }
    }

    // --- 2. Errors inside a transaction ---

    @Test
    void oneFailedStatementAbortsTheWholeTransaction() throws Exception {
        Connection c = connect(true);
        execute(c, "UPDATE demo SET budget = 150 WHERE id = 1");

        assertEquals("23505", refusal(() -> execute(c, "INSERT INTO demo (id, budget) VALUES (1, 0)")),
                "a duplicate key (unique_violation)");
        assertEquals("25P02", refusal(() -> number(c, "SELECT 1")),
                "in_failed_sql_transaction: even a harmless SELECT is refused until the transaction ends");

        c.rollback();
        assertEquals(100, budget(c, 1), "the update before the error went too");
    }

    @Test
    void aSavepointKeepsTheWorkBeforeIt() throws Exception {
        Connection c = connect(true);
        execute(c, "UPDATE demo SET budget = 150 WHERE id = 1");
        Savepoint beforeRiskyStep = c.setSavepoint();

        assertEquals("23505", refusal(() -> execute(c, "INSERT INTO demo (id, budget) VALUES (1, 0)")));
        c.rollback(beforeRiskyStep);        // back to the savepoint, not to the start
        c.commit();

        assertEquals(150, budget(connect(false), 1));
    }

    // --- 3. Isolation levels ---

    @Test
    void readCommittedSeesOtherCommitsMidTransaction() throws Exception {
        Connection reader = connect(true);                  // READ COMMITTED, PostgreSQL's default
        Connection writer = connect(false);

        assertEquals(100, budget(reader, 1));
        update(writer, "UPDATE demo SET budget = 150 WHERE id = 1");
        assertEquals(150, budget(reader, 1), "a non-repeatable read: same query, same transaction, new answer");
    }

    @Test
    void repeatableReadKeepsOneSnapshot() throws Exception {
        Connection reader = connect(true);
        reader.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        Connection writer = connect(false);

        assertEquals(100, budget(reader, 1), "the first query takes the snapshot");
        update(writer, "UPDATE demo SET budget = 150 WHERE id = 1");
        assertEquals(100, budget(reader, 1), "still the snapshot");

        reader.commit();
        assertEquals(150, budget(reader, 1), "a new transaction, a new snapshot");
    }

    @Test
    void readThenWriteUnderReadCommittedLosesAnUpdate() throws Exception {
        Connection tab1 = connect(true);
        Connection tab2 = connect(true);

        // Each "browser tab" reads the budget, adds to it in Java and writes the result.
        int seen1 = budget(tab1, 1);
        int seen2 = budget(tab2, 1);
        update(tab1, "UPDATE demo SET budget = " + (seen1 + 10) + " WHERE id = 1");
        tab1.commit();
        update(tab2, "UPDATE demo SET budget = " + (seen2 + 20) + " WHERE id = 1");
        tab2.commit();

        assertEquals(120, budget(connect(false), 1), "tab 1's +10 was silently overwritten: a lost update");
    }

    @Test
    void repeatableReadRefusesTheSecondWriterInstead() throws Exception {
        Connection tab1 = connect(true);
        Connection tab2 = connect(true);
        tab1.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        tab2.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);

        int seen1 = budget(tab1, 1);
        int seen2 = budget(tab2, 1);
        update(tab1, "UPDATE demo SET budget = " + (seen1 + 10) + " WHERE id = 1");
        tab1.commit();

        assertEquals("40001", refusal(() -> update(tab2, "UPDATE demo SET budget = " + (seen2 + 20)
                + " WHERE id = 1")), "serialization_failure: retry the whole transaction");
        tab2.rollback();
        assertEquals(110, budget(connect(false), 1), "nothing was lost; tab 2 must start again");
    }

    // --- 4. Locks ---

    @Test
    void selectForUpdateMakesASecondWriterWait() throws Exception {
        Connection holder = connect(true);
        Connection other = connect(true);

        assertEquals(100, number(holder, "SELECT budget FROM demo WHERE id = 1 FOR UPDATE"));
        execute(other, "SET LOCAL lock_timeout = '200ms'");   // wait at most 200 ms instead of until commit
        assertEquals("55P03", refusal(() -> update(other, "UPDATE demo SET budget = 0 WHERE id = 1")),
                "lock_not_available: it had to wait for the holder");
        other.rollback();
        assertEquals(1, update(other, "UPDATE demo SET budget = 0 WHERE id = 2"), "other rows are not locked");
        other.rollback();

        holder.commit();                                      // the lock ends with the transaction
        assertEquals(1, update(other, "UPDATE demo SET budget = 0 WHERE id = 1"));
        other.commit();
    }

    @Test
    void locksTakenInOppositeOrderDeadlockAndOneTransactionIsCancelled() throws Exception {
        Connection a = connect(true);
        Connection b = connect(true);
        Connection watcher = connect(false);
        update(a, "UPDATE demo SET budget = 101 WHERE id = 1");   // a holds row 1
        update(b, "UPDATE demo SET budget = 202 WHERE id = 2");   // b holds row 2

        // a now wants row 2 and waits for b...
        CompletableFuture<String> aWants2 = CompletableFuture.supplyAsync(() -> {
            try {
                update(a, "UPDATE demo SET budget = 102 WHERE id = 2");
                return "done";
            } catch (SQLException e) {
                return e.getSQLState();
            }
        });
        long deadline = System.currentTimeMillis() + 5000;
        while (number(watcher, "SELECT count(*) FROM pg_locks WHERE NOT granted") == 0) {
            assertTrue(System.currentTimeMillis() < deadline, "a never started waiting");
            Thread.sleep(20);
        }
        // ...and b wants row 1, held by a: each waits for the other. After deadlock_timeout (1 s by default)
        // PostgreSQL notices and cancels one of them.
        String bWants1;
        try {
            update(b, "UPDATE demo SET budget = 201 WHERE id = 1");
            bWants1 = "done";
        } catch (SQLException e) {
            bWants1 = e.getSQLState();
            b.rollback();                   // b was the victim; its locks go, so a can go on
        }
        String aResult = aWants2.get(10, TimeUnit.SECONDS);
        if (!"done".equals(aResult)) {
            a.rollback();
        }

        assertEquals(List.of("40P01", "done"),
                "40P01".equals(bWants1) ? List.of(bWants1, aResult) : List.of(aResult, bWants1),
                "exactly one was cancelled with deadlock_detected, the other finished");
    }

    // --- 5. Optimistic locking (item 4's approach) ---

    @Test
    void aVersionCheckRefusesAStaleSaveWithoutHoldingAnyLock() throws Exception {
        Connection tab1 = connect(false);
        Connection tab2 = connect(false);

        // Both tabs loaded version 1. No lock is held while the user thinks.
        int version1 = number(tab1, "SELECT version FROM demo WHERE id = 1");
        int version2 = number(tab2, "SELECT version FROM demo WHERE id = 1");

        assertEquals(1, update(tab1, "UPDATE demo SET budget = 110, version = version + 1 "
                + "WHERE id = 1 AND version = " + version1), "tab 1 saves first");
        assertEquals(0, update(tab2, "UPDATE demo SET budget = 120, version = version + 1 "
                + "WHERE id = 1 AND version = " + version2), "tab 2's version is stale: 0 rows, a conflict to report");

        assertEquals(110, budget(tab1, 1));
        assertEquals(2, number(tab1, "SELECT version FROM demo WHERE id = 1"));
    }
}
