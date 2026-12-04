CREATE TABLE harbor_ledgers (
  user_id BIGINT NOT NULL,
  ledger JSON NOT NULL,
  PRIMARY KEY (user_id),
  CONSTRAINT fk_harbor_ledger_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB;
