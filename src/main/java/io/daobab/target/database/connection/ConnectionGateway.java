package io.daobab.target.database.connection;

import io.daobab.error.DaobabSQLException;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class ConnectionGateway {
    private ConnectionGateway() {
    }

    public static void closeConnectionIfOpened(Connection conn) {
        if (conn != null) {
            try {
                if (!conn.isClosed()) conn.close();
            } catch (SQLException e) {
                throw new DaobabSQLException(e);
            }
        }
    }

    /**
     * Turns autoCommit off to run a transaction on the connection. A connection the pool already hands out with
     * autoCommit off is left as it is.
     *
     * @return whether autoCommit was turned off here, which {@link #endTransaction} needs to turn it back on
     */
    public static boolean turnAutoCommitOff(Connection conn) throws SQLException {
        if (!conn.getAutoCommit()) {
            return false;
        }
        conn.setAutoCommit(false);
        return true;
    }

    /**
     * Commits or rolls back the transaction run on the connection, then turns autoCommit back on if
     * {@link #turnAutoCommitOff} turned it off. A pool that does not reset autoCommit would otherwise hand the
     * connection out with autoCommit still off, and the next borrower's non-transactional writes would never be
     * committed. The connection itself is not closed.
     * <p>
     * A commit that fails is rolled back. AutoCommit is turned back on only once the transaction has ended,
     * because JDBC commits any pending work when autoCommit is turned on.
     *
     * @param restoreAutoCommit what {@link #turnAutoCommitOff} returned
     * @throws SQLException the failure of the commit or rollback, with any failure of the cleanup suppressed
     */
    public static void endTransaction(Connection conn, boolean commit, boolean restoreAutoCommit) throws SQLException {
        try {
            if (commit) {
                conn.commit();
            } else {
                conn.rollback();
            }
        } catch (SQLException e) {
            if (commit && rolledBack(conn, e) && restoreAutoCommit) {
                turnAutoCommitOn(conn, e);
            }
            throw e;
        }
        if (restoreAutoCommit) {
            conn.setAutoCommit(true);
        }
    }

    private static boolean rolledBack(Connection conn, SQLException failure) {
        try {
            conn.rollback();
            return true;
        } catch (SQLException e) {
            failure.addSuppressed(e);
            return false;
        }
    }

    private static void turnAutoCommitOn(Connection conn, SQLException failure) {
        try {
            conn.setAutoCommit(true);
        } catch (SQLException e) {
            failure.addSuppressed(e);
        }
    }

}
