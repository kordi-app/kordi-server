package com.kordi_api.admin;

import jakarta.persistence.*;

@Entity
@Table(
    name = "admin_sessions",
    indexes = @Index(name = "idx_admin_session_idle", columnList = "idle_until_ms"))
class AdminSessionRecord {
  @Id
  @Column(name = "token_hash", columnDefinition = "char(64)")
  String tokenHash;

  @Column(name = "account_key", length = 64, nullable = false)
  String accountKey;

  @Column(name = "expires_ms", nullable = false)
  long expiresMs;

  @Column(name = "idle_until_ms", nullable = false)
  long idleUntilMs;
}
