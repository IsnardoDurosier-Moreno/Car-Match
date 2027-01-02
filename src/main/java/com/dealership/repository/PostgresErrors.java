package com.dealership.repository;

import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;

import java.sql.SQLException;

/** Recognising the refusals the repositories turn into their own exceptions. */
final class PostgresErrors {

    /** SQLSTATE 23505: a unique constraint or unique index refused a second equal value. */
    static final String UNIQUE_VIOLATION = "23505";

    private PostgresErrors() {
    }

    /** True if {@code e} is a duplicate refused by the named unique index or constraint (and no other). */
    static boolean isUniqueViolation(SQLException e, String constraintName) {
        if (!UNIQUE_VIOLATION.equals(e.getSQLState()) || !(e instanceof PSQLException psql)) {
            return false;
        }
        ServerErrorMessage detail = psql.getServerErrorMessage();
        return detail != null && constraintName.equals(detail.getConstraint());
    }
}
