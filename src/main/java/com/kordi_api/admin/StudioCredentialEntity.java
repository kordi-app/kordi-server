package com.kordi_api.admin;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.ColumnDefault;

/** Schema mapping for the separate studio login credentials. */
@Entity
@Table(
    name = "studio_credentials",
    uniqueConstraints = {
      @UniqueConstraint(name = "uq_studio_email", columnNames = "email"),
      @UniqueConstraint(name = "uq_studio_credential_key", columnNames = "credential_key")
    })
class StudioCredentialEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(
      nullable = false,
      columnDefinition = "varchar(254) character set utf8mb4 collate utf8mb4_bin")
  private String email;

  @Column(name = "password_hash", nullable = false, length = 255)
  private String passwordHash;

  @Column(name = "credential_key", nullable = false, columnDefinition = "char(36)")
  private String credentialKey;

  @Column(nullable = false)
  @ColumnDefault("true")
  private boolean enabled;

  protected StudioCredentialEntity() {}
}
