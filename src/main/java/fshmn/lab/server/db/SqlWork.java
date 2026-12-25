package fshmn.lab.server.db;

import java.sql.Connection;
import java.sql.SQLException;

/** Punë që kryhet me një lidhje JDBC (brenda ose jashtë transaksionit). */
@FunctionalInterface
public interface SqlWork<T> {
    T run(Connection connection) throws SQLException;
}
