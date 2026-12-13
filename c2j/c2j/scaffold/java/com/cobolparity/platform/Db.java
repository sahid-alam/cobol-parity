package com.cobolparity.platform;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/** JDBC connection for translated EXEC SQL (url/user/password from system properties db.*). */
public final class Db {
  private Db() {}

  public static Connection connection() throws SQLException {
    return DriverManager.getConnection(
        System.getProperty("db.url", "jdbc:postgresql://localhost/carddemo"),
        System.getProperty("db.user", "carddemo"),
        System.getProperty("db.password", ""));
  }
}
