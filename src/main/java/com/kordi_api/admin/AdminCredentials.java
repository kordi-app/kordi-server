package com.kordi_api.admin;

import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class AdminCredentials {
  static final long ROOT_ID = 1L;
  private final JdbcTemplate jdbc;

  AdminCredentials(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  Optional<Credential> root() {
    return jdbc
        .query(
            "select email, password_hash, credential_key, enabled from admin_credentials where id = ?",
            (row, index) ->
                new Credential(
                    row.getString("email"),
                    row.getString("password_hash"),
                    row.getString("credential_key"),
                    row.getBoolean("enabled")),
            ROOT_ID)
        .stream()
        .findFirst();
  }

  boolean permits(String key) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "select exists(select 1 from admin_credentials where id = ? and enabled = true and credential_key = ?)",
            Boolean.class,
            ROOT_ID,
            key));
  }

  record Credential(String email, String hash, String key, boolean enabled) {}
}
