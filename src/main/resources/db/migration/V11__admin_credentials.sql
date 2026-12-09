CREATE TABLE admin_credentials (
  id BIGINT NOT NULL,
  email VARCHAR(254) NOT NULL,
  password_hash VARCHAR(255) NOT NULL,
  credential_key CHAR(36) NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  PRIMARY KEY (id),
  CONSTRAINT chk_single_root_admin CHECK (id = 1)
) ENGINE=InnoDB;
