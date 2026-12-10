CREATE TABLE guest_world_visits (
  visit_id CHAR(36) NOT NULL,
  entered_at_ms BIGINT NOT NULL,
  PRIMARY KEY (visit_id),
  KEY idx_guest_world_entered (entered_at_ms)
) ENGINE=InnoDB;
