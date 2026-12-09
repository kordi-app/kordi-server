CREATE TABLE admin_credentials (
  id BIGINT NOT NULL,
  email VARCHAR(254) NOT NULL,
  password_hash VARCHAR(255) NOT NULL,
  credential_key CHAR(36) NOT NULL,
  enabled BIT(1) NOT NULL DEFAULT b'1',
  PRIMARY KEY (id),
  CONSTRAINT chk_single_root_admin CHECK (id = 1)
) ENGINE=InnoDB;
