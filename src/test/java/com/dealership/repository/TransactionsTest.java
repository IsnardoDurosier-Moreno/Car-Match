package com.dealership.repository;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * {@link Transactions}: work commits as a whole or not at all. These tests commit, so they use a database of their
 * own, and a small practice table emptied before each test.
 */
class TransactionsTest {

    private static final String NAME = "car_dealership_transactions_runner_test";
    private static DataSource db;
    private Transactions transactions;

    @BeforeAll
    static void createDatabase() throws Exception {
        String skip = TestDatabase.skipReason();
        assumeTrue(skip == null, () -> skip);
        db = TestDatabase.freshDatabase(NAME);
        execute("CREATE TABLE tx_demo (id INTEGER PRIMARY KEY)");
    }

    @BeforeEach
    void empty() throws SQLException {
        execute("DELETE FROM tx_demo");
        transactions = new Transactions(db);
    }

    private static void execute(String sql) throws SQLException {
        try (Connection c = db.getConnection(); Statement s = c.createStatement()) {
            s.execute(sql);
        }
    }

    /** Through a separate connection: only what was committed. */
    private static int rows() throws SQLException {
        try (Connection c = db.getConnection(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT count(*) FROM tx_demo")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static void insert(Connection conn, int id) throws SQLException {
        try (Statement s = conn.createStatement()) {
            s.execute("INSERT INTO tx_demo VALUES (" + id + ")");
        }
    }

    @Test
    void workThatReturnsIsCommittedAndItsResultComesBack() throws Exception {
        String result = transactions.inTransaction(conn -> {
            insert(conn, 1);
            insert(conn, 2);
            return "done";
        });
        assertEquals("done", result);
        assertEquals(2, rows());
    }

    @Test
    void anSqlErrorHalfwayUndoesTheWorkBeforeItAndIsReportedAsARepositoryException() throws Exception {
        RepositoryException e = assertThrows(RepositoryException.class, () -> transactions.inTransaction(conn -> {
            insert(conn, 1);
            insert(conn, 1);        // duplicate key
            return null;
        }));
        assertEquals("23505", assertInstanceOf(SQLException.class, e.getCause()).getSQLState());
        assertEquals(0, rows());
    }

    @Test
    void aRuntimeExceptionHalfwayUndoesTheWorkAndReachesTheCallerUnchanged() throws Exception {
        IllegalStateException thrown = new IllegalStateException("refused halfway");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> transactions.inTransaction(conn -> {
            insert(conn, 1);
            throw thrown;
        }));
        assertSame(thrown, e);
        assertEquals(0, rows());
    }

    @Test
    void anErrorHalfwayUndoesTheWorkToo() throws Exception {
        assertThrows(AssertionError.class, () -> transactions.inTransaction(conn -> {
            insert(conn, 1);
            throw new AssertionError("a bug");
        }));
        assertEquals(0, rows());
    }

    /**
     * A pool hands the same connection to the next borrower, so the runner must end a failed transaction itself
     * (closing a plain connection would discard the work anyway, and hide a missing rollback).
     */
    @Test
    void afterAFailureTheConnectionIsHandedBackWithNothingPending() throws Exception {
        try (Connection shared = db.getConnection()) {
            DataSource sameConnection = (DataSource) Proxy.newProxyInstance(DataSource.class.getClassLoader(),
                    new Class<?>[] {DataSource.class}, (proxy, method, args) -> {
                        if (!method.getName().equals("getConnection")) {
                            throw new UnsupportedOperationException(method.getName());
                        }
                        return Proxy.newProxyInstance(Connection.class.getClassLoader(),
                                new Class<?>[] {Connection.class}, (p, m, a) -> m.getName().equals("close")
                                        ? null                  // kept open, like a pooled connection
                                        : invoke(shared, m, a));
                    });
            assertThrows(IllegalStateException.class, () -> new Transactions(sameConnection).inTransaction(conn -> {
                insert(conn, 1);
                throw new IllegalStateException("refused halfway");
            }));
            shared.commit();        // the next borrower commits its own work: none of the failed work may come along
        }
        assertEquals(0, rows());
    }

    private static Object invoke(Object target, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    @Test
    void nothingIsVisibleToOthersBeforeTheCommit() throws Exception {
        int seenDuringTheWork = transactions.inTransaction(conn -> {
            insert(conn, 1);
            return rows();          // another connection, while this transaction is still open
        });
        assertEquals(0, seenDuringTheWork);
        assertEquals(1, rows());
    }
}
