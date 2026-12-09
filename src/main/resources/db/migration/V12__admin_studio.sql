CREATE TABLE studio_credentials (
  id BIGINT NOT NULL AUTO_INCREMENT,
  email VARCHAR(254) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
  password_hash VARCHAR(255) NOT NULL,
  credential_key CHAR(36) NOT NULL,
  enabled BIT(1) NOT NULL DEFAULT b'1',
  PRIMARY KEY (id),
  UNIQUE KEY uq_studio_email (email),
  UNIQUE KEY uq_studio_credential_key (credential_key)
) ENGINE=InnoDB;

CREATE TABLE studio_preview (
  id TINYINT NOT NULL,
  revision CHAR(36) NOT NULL,
  filename VARCHAR(100) NOT NULL,
  glb MEDIUMBLOB NOT NULL,
  published_at TIMESTAMP(6) NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT chk_studio_preview_slot CHECK (id = 1)
) ENGINE=InnoDB;
