package com.kordi_api.admin;

import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
class AdminCredentials {
  static final long ROOT_ID = 1L;
  private final JdbcTemplate jdbc;

  AdminCredentials(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  Optional<Credential> findForLogin(String email) {
    return jdbc
        .query(
            """
            select 0 as priority, password_hash, credential_key, enabled
            from admin_credentials where id = 1 and cast(email as binary) = cast(? as binary)
            union all
            select 1 as priority, password_hash, credential_key, enabled
            from studio_credentials where email = ?
            order by priority limit 1
            """,
            (row, index) ->
                new Credential(
                    row.getString("password_hash"),
                    row.getString("credential_key"),
                    row.getBoolean("enabled"),
                    row.getInt("priority") == 0),
            email,
            email)
        .stream()
        .findFirst();
  }

  Optional<AdminSessions.Actor> findActor(String key, boolean root) {
    RowMapper<AdminSessions.Actor> actor =
        (row, index) -> new AdminSessions.Actor(row.getLong("id"), root);
    String query =
        root
            ? "select id from admin_credentials where id = 1 and enabled = true and credential_key"
                  + " = ?"
            : "select id from studio_credentials where enabled = true and credential_key = ?";
    return jdbc.query(query, actor, key).stream().findFirst();
  }

  record Credential(String hash, String key, boolean enabled, boolean root) {}
}
