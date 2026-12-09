package com.kordi_api.admin;

import jakarta.persistence.CheckConstraint;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.ColumnDefault;

/**
 * Schema mapping. Credentials are only read by the auth service and written by the operator CLI.
 */
@Entity
@Table(
    name = "admin_credentials",
    check = @CheckConstraint(name = "chk_single_root_admin", constraint = "id = 1"))
class AdminCredentialEntity {
  @Id private Long id;

  @Column(nullable = false, length = 254)
  private String email;

  @Column(name = "password_hash", nullable = false)
  private String passwordHash;

  @Column(name = "credential_key", nullable = false, columnDefinition = "char(36)")
  private String credentialKey;

  @Column(nullable = false)
  @ColumnDefault("true")
  private boolean enabled;

  protected AdminCredentialEntity() {}
}
