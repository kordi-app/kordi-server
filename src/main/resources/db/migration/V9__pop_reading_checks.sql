CREATE TABLE pop_reading_attempt (
  id bigint NOT NULL AUTO_INCREMENT,
  user_id bigint NOT NULL,
  stage varchar(12) NOT NULL,
  attempt_id varchar(36) NOT NULL,
  started_at bigint NOT NULL,
  review_at bigint NOT NULL,
  results varchar(80) NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_pop_reading_stage (user_id, stage),
  CONSTRAINT fk_pop_reading_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
) ENGINE=InnoDB;
