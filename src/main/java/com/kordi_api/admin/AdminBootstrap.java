package com.kordi_api.admin;

import java.io.Console;
import java.nio.CharBuffer;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.UUID;

/** Interactive operator command. Never accept passwords as arguments or environment variables. */
public final class AdminBootstrap {
  private static final String CREATE = "--bootstrap-admin";
  private static final String ROTATE = "--rotate-admin-credentials";
  private static final String STUDIO_SET = "--set-studio-credentials";
  private static final String STUDIO_DISABLE = "--disable-studio-account";

  private AdminBootstrap() {}

  public static boolean requested(String[] args) {
    return args.length > 0
        && (CREATE.equals(args[0])
            || ROTATE.equals(args[0])
            || STUDIO_SET.equals(args[0])
            || STUDIO_DISABLE.equals(args[0]));
  }

  public static int run(String[] args) {
    Console console = System.console();
    if (args.length != 1 || console == null) {
      System.err.println(
          "Run this command from an interactive terminal, without credential arguments.");
      return 1;
    }
    boolean studio = STUDIO_SET.equals(args[0]) || STUDIO_DISABLE.equals(args[0]);
    String email =
        AdminPassword.email(
            console.readLine(studio ? "Studio account email: " : "Root admin email: "));
    if (email == null) {
      console.printf("Enter a valid email address.%n");
      return 1;
    }
    if (STUDIO_DISABLE.equals(args[0])) {
      try (Connection db = connect();
          var statement =
              db.prepareStatement(
                  "update studio_credentials set enabled = false where email = ?")) {
        statement.setString(1, email);
        boolean disabled = statement.executeUpdate() == 1;
        console.printf(disabled ? "Studio account disabled.%n" : "No matching studio account.%n");
        return disabled ? 0 : 1;
      } catch (SQLException | IllegalStateException error) {
        console.printf("Could not disable account. Check the database connection and migration.%n");
        return 1;
      }
    }
    char[] password =
        console.readPassword(
            studio ? "New studio account password: " : "New root admin password: ");
    char[] confirmation = null;
    try {
      if (password == null || !AdminPassword.valid(CharBuffer.wrap(password))) {
        console.printf(
            "Use %d–%d characters.%n", AdminPassword.MIN_LENGTH, AdminPassword.MAX_LENGTH);
        return 1;
      }
      confirmation = console.readPassword("Repeat password: ");
      if (!Arrays.equals(password, confirmation)) {
        console.printf("The passwords do not match.%n");
        return 1;
      }
      try (Connection db = connect()) {
        if (studio) {
          boolean saved = setStudio(db, email, AdminPassword.hash(CharBuffer.wrap(password)));
          console.printf(
              saved
                  ? "Studio credentials saved.%n"
                  : "Use an email different from the root account.%n");
          return saved ? 0 : 1;
        }
        boolean saved =
            write(db, email, AdminPassword.hash(CharBuffer.wrap(password)), ROTATE.equals(args[0]));
        console.printf(
            saved ? "Root admin credentials saved.%n" : "No root admin exists to rotate.%n");
        return saved ? 0 : 1;
      } catch (SQLException error) {
        if ("23000".equals(error.getSQLState()) && CREATE.equals(args[0])) {
          console.printf("A root admin already exists. Use the rotation command to replace it.%n");
        } else {
          console.printf(
              "Could not save credentials. Check the database connection and migration.%n");
        }
        return 1;
      } catch (IllegalStateException error) {
        console.printf("The API database connection settings are missing.%n");
        return 1;
      }
    } finally {
      if (password != null) Arrays.fill(password, '\0');
      if (confirmation != null) Arrays.fill(confirmation, '\0');
    }
  }

  static boolean setStudio(Connection db, String email, String hash) throws SQLException {
    try (var check =
        db.prepareStatement(
            "select 1 from admin_credentials where id = 1 and cast(email as binary) = cast(? as"
                + " binary)")) {
      check.setString(1, email);
      try (var root = check.executeQuery()) {
        if (root.next()) return false;
      }
    }
    try (var statement =
        db.prepareStatement(
            """
insert into studio_credentials (email, password_hash, credential_key) values (?, ?, ?) as incoming
on duplicate key update password_hash = incoming.password_hash,
  credential_key = incoming.credential_key, enabled = true
""")) {
      statement.setString(1, email);
      statement.setString(2, hash);
      statement.setString(3, UUID.randomUUID().toString());
      return statement.executeUpdate() > 0;
    }
  }

  static boolean write(Connection db, String email, String hash, boolean rotate)
      throws SQLException {
    String sql =
        rotate
            ? "update admin_credentials set email = ?, password_hash = ?, credential_key = ?,"
                  + " enabled = true where id = ?"
            : "insert into admin_credentials (email, password_hash, credential_key, id) values (?,"
                  + " ?, ?, ?)";
    try (var statement = db.prepareStatement(sql)) {
      statement.setString(1, email);
      statement.setString(2, hash);
      statement.setString(3, UUID.randomUUID().toString());
      statement.setLong(4, AdminCredentials.ROOT_ID);
      return statement.executeUpdate() == 1;
    }
  }

  private static Connection connect() throws SQLException {
    try {
      Class.forName("com.mysql.cj.jdbc.Driver");
    } catch (ClassNotFoundException missingDriver) {
      throw new SQLException("MySQL driver unavailable", missingDriver);
    }
    return DriverManager.getConnection(
        required("DB_URL"), required("DB_USERNAME"), required("DB_PASSWORD"));
  }

  private static String required(String name) {
    String value = System.getenv(name);
    if (value == null || value.isBlank()) throw new IllegalStateException();
    return value;
  }
}
