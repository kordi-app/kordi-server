CREATE TABLE admin_sessions (
  token_hash CHAR(64) NOT NULL,
  account_key VARCHAR(64) NOT NULL,
  expires_ms BIGINT NOT NULL,
  idle_until_ms BIGINT NOT NULL,
  PRIMARY KEY (token_hash),
  INDEX idx_admin_session_idle (idle_until_ms)
) ENGINE=InnoDB;

CREATE TABLE guest_world_events (
  id BIGINT NOT NULL AUTO_INCREMENT,
  visit_id CHAR(36) NOT NULL,
  at_ms BIGINT NOT NULL,
  kind VARCHAR(16) NOT NULL,
  region VARCHAR(32) NOT NULL,
  detail VARCHAR(32) NOT NULL,
  PRIMARY KEY (id),
  INDEX idx_guest_event_visit (visit_id, id),
  CONSTRAINT fk_guest_event_visit FOREIGN KEY (visit_id) REFERENCES guest_world_visits(visit_id)
) ENGINE=InnoDB;
